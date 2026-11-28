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
 * - auth:refresh:{hash}      → userId (TTL = 만료시간). '로그인 상태 유지'한 토큰
 * - auth:refresh-session:{hash} → userId (TTL 같음). 상태 유지 안 한 토큰은 여기에만 저장.
 *   이 키를 모르는 예전 버전(롤링 배포, 롤백)은 세션 토큰을 못 찾아서 401(다시 로그인)이 됨. 14일 쿠키로 바뀌지는 않음
 * - auth:refresh-used:{hash} → userId. 교체되고 폐기된 토큰. 다시 들어오면 탈취로 봄
 * - auth:refresh-grace:{hash} → 교체 직후 잠깐만 있는 키. 있는 동안 다시 온 건 탈취로 안 봄
 * - auth:refresh-user:{userId} → 그 계정의 살아있는 토큰 해시 Set. 전부 폐기할 때 씀
 * - auth:refresh-auth-time:{hash} → 그 토큰 줄기가 시작된 로그인 시각(epoch ms). TTL 같음
 * - auth:refresh-revoked:{userId} → 관리자가 그 계정 토큰을 전부 폐기한 시각(epoch ms). TTL = refresh 만료.
 *   폐기와 동시에 진행 중이던 로그인, 재발급이 폐기 뒤에 새 토큰을 저장해도, 로그인 시각이 이보다 앞서면 재발급 때 거절
 */
@Repository
@RequiredArgsConstructor
public class RefreshTokenRepository {

    private static final String TOKEN_KEY = "auth:refresh:";
    private static final String USED_KEY = "auth:refresh-used:";
    private static final String GRACE_KEY = "auth:refresh-grace:";
    private static final String USER_KEY = "auth:refresh-user:";
    private static final String SESSION_KEY = "auth:refresh-session:";
    private static final String AUTH_TIME_KEY = "auth:refresh-auth-time:";
    private static final String REVOKED_KEY = "auth:refresh-revoked:";

    /** 세션 토큰을 먼저 보고, 없으면 상태 유지 토큰. 꺼낸 쪽을 같이 돌려줌 (GETDEL이라 같은 토큰은 한 요청만 받음) */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> CONSUME = RedisScript.of("""
            local authTime = redis.call('GETDEL', KEYS[3]) or '0'
            local owner = redis.call('GETDEL', KEYS[2])
            if owner then
                return {owner, 'session', authTime}
            end
            owner = redis.call('GETDEL', KEYS[1])
            if owner then
                return {owner, 'remember', authTime}
            end
            return {}
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    public void save(String tokenHash, UUID userId, boolean remember, long authTime, Duration ttl) {
        // 로그인 시각을 먼저. 토큰만 있고 시각이 빠지면 0으로 읽혀서 폐기 표시가 있는 계정이면 거절됨 (안전한 쪽)
        redisTemplate.opsForValue().set(AUTH_TIME_KEY + tokenHash, String.valueOf(authTime), ttl);
        String key = (remember ? TOKEN_KEY : SESSION_KEY) + tokenHash;
        redisTemplate.opsForValue().set(key, userId.toString(), ttl);
        redisTemplate.opsForSet().add(USER_KEY + userId, tokenHash);
        redisTemplate.expire(USER_KEY + userId, ttl);
    }

    /** 조회와 삭제를 GETDEL 한 번에 함. 같은 토큰으로 동시에 두 번 와도 한 쪽만 userId를 받음 */
    /** 예전에 저장된 토큰은 전부 auth:refresh:라 상태 유지로 읽힘 (예전엔 항상 14일 쿠키였음) */
    public Optional<RefreshTokenOwner> getAndDelete(String tokenHash) {
        List<?> result = redisTemplate.execute(CONSUME,
                List.of(TOKEN_KEY + tokenHash, SESSION_KEY + tokenHash, AUTH_TIME_KEY + tokenHash));
        if (result == null || result.size() < 2) {
            return Optional.empty();
        }
        UUID userId = UUID.fromString(String.valueOf(result.get(0)));
        boolean session = "session".equals(String.valueOf(result.get(1)));
        long authTime = result.size() > 2 ? parseLong(result.get(2)) : 0;
        redisTemplate.opsForSet().remove(USER_KEY + userId, tokenHash);
        return Optional.of(new RefreshTokenOwner(userId, !session, authTime));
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
            redisTemplate.delete(hashes.stream().map(hash -> AUTH_TIME_KEY + hash).toList());
        }
        redisTemplate.delete(USER_KEY + userId);
    }

    /** 폐기 시각을 남김. 이미 더 늦은 값이 있으면 그대로 (두 관리자가 거의 같이 폐기한 경우) */
    public void markRevoked(UUID userId, long revokedAt, Duration ttl) {
        String key = REVOKED_KEY + userId;
        long current = parseLong(redisTemplate.opsForValue().get(key));
        redisTemplate.opsForValue().set(key, String.valueOf(Math.max(current, revokedAt)), ttl);
    }

    /** 폐기 표시가 없으면 0 */
    public long revokedAt(UUID userId) {
        return parseLong(redisTemplate.opsForValue().get(REVOKED_KEY + userId));
    }

    private static long parseLong(Object value) {
        if (value == null) {
            return 0;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
