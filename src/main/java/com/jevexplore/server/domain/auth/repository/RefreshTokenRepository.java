package com.jevexplore.server.domain.auth.repository;

import com.jevexplore.server.domain.auth.dto.RefreshTokenOwner;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * refresh token은 원문 말고 SHA-256 해시로만 Redis에 저장.
 * - auth:refresh:{hash}      → userId (TTL = 만료시간)
 * - auth:refresh-session:{hash} → '로그인 상태 유지'를 안 한 토큰에만 있음 (TTL 같음). 값에 표시를 붙이지 않고 키를 따로 둔 건
 *   롤링 배포나 롤백 중에 이 키를 모르는 예전 버전이 토큰을 받아도 userId를 그대로 읽게 하려고
 * - auth:refresh-used:{hash} → userId. 교체되고 폐기된 토큰. 다시 들어오면 탈취로 봄
 * - auth:refresh-grace:{hash} → 교체 직후 잠깐만 있는 키. 있는 동안 다시 온 건 탈취로 안 봄
 * - auth:refresh-user:{userId} → 그 계정의 살아있는 토큰 해시 Set. 전부 폐기할 때 씀
 */
@Repository
@RequiredArgsConstructor
public class RefreshTokenRepository {

    private static final String TOKEN_KEY = "auth:refresh:";
    private static final String USED_KEY = "auth:refresh-used:";
    private static final String GRACE_KEY = "auth:refresh-grace:";
    private static final String USER_KEY = "auth:refresh-user:";
    private static final String SESSION_KEY = "auth:refresh-session:";

    /** 토큰과 상태 유지 표시를 같은 만료로 한 번에 저장. 따로 저장하면 표시가 먼저 만료돼서 세션 토큰이 14일 쿠키로 바뀔 수 있음 */
    private static final RedisScript<Long> SAVE = RedisScript.of("""
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            if ARGV[3] == 'session' then
                redis.call('SET', KEYS[2], '1', 'PX', ARGV[2])
            end
            return 1
            """, Long.class);

    /** 토큰을 꺼낸 요청만 표시까지 같이 꺼냄. 표시가 있으면 두 번째 값이 'session' */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> CONSUME = RedisScript.of("""
            local owner = redis.call('GETDEL', KEYS[1])
            if not owner then
                return {}
            end
            local session = redis.call('GETDEL', KEYS[2])
            if session then
                return {owner, 'session'}
            end
            return {owner, 'remember'}
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    public void save(String tokenHash, UUID userId, boolean remember, Duration ttl) {
        redisTemplate.execute(SAVE, List.of(TOKEN_KEY + tokenHash, SESSION_KEY + tokenHash),
                userId.toString(), String.valueOf(ttl.toMillis()), remember ? "remember" : "session");
        redisTemplate.opsForSet().add(USER_KEY + userId, tokenHash);
        redisTemplate.expire(USER_KEY + userId, ttl);
    }

    /** 조회와 삭제를 GETDEL 한 번에 함. 같은 토큰으로 동시에 두 번 와도 한 쪽만 userId를 받음 */
    /** 표시 키가 없으면(예전에 저장된 토큰 포함) 상태 유지로 읽음 */
    public Optional<RefreshTokenOwner> getAndDelete(String tokenHash) {
        List<?> result = redisTemplate.execute(CONSUME, List.of(TOKEN_KEY + tokenHash, SESSION_KEY + tokenHash));
        if (result == null || result.size() < 2) {
            return Optional.empty();
        }
        UUID userId = UUID.fromString(String.valueOf(result.get(0)));
        boolean session = "session".equals(String.valueOf(result.get(1)));
        redisTemplate.opsForSet().remove(USER_KEY + userId, tokenHash);
        return Optional.of(new RefreshTokenOwner(userId, !session));
    }

    /** grace를 먼저 저장함. 동시 요청이 used만 보고 grace는 못 본 채로 전체 폐기하는 틈이 없게 */
    public void markUsed(String tokenHash, UUID userId, Duration ttl, Duration grace) {
        redisTemplate.opsForValue().set(GRACE_KEY + tokenHash, "1", grace);
        redisTemplate.opsForValue().set(USED_KEY + tokenHash, userId.toString(), ttl);
    }

    public boolean isInGracePeriod(String tokenHash) {
        return Boolean.TRUE.equals(redisTemplate.hasKey(GRACE_KEY + tokenHash));
    }

    public Optional<UUID> findUsedTokenOwner(String tokenHash) {
        return Optional.ofNullable(redisTemplate.opsForValue().get(USED_KEY + tokenHash)).map(UUID::fromString);
    }

    public void deleteAllByUserId(UUID userId) {
        Set<String> hashes = redisTemplate.opsForSet().members(USER_KEY + userId);
        if (hashes != null && !hashes.isEmpty()) {
            redisTemplate.delete(hashes.stream().map(hash -> TOKEN_KEY + hash).toList());
            redisTemplate.delete(hashes.stream().map(hash -> SESSION_KEY + hash).toList());
        }
        redisTemplate.delete(USER_KEY + userId);
    }
}
