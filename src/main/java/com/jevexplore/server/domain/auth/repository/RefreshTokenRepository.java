package com.jevexplore.server.domain.auth.repository;

import com.jevexplore.server.domain.auth.dto.RefreshTokenOwner;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * refresh token은 원문 말고 SHA-256 해시로만 Redis에 저장.
 * - auth:refresh:{hash}      → userId. 상태 유지 안 했으면 userId + ";session" (TTL = 만료시간)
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

    /** '로그인 상태 유지' 안 한 토큰 표시. 이 표시가 생기기 전에 저장된 토큰(userId만)은 상태 유지로 읽음 */
    private static final String SESSION_SUFFIX = ";session";

    private final StringRedisTemplate redisTemplate;

    public void save(String tokenHash, UUID userId, boolean remember, Duration ttl) {
        String value = remember ? userId.toString() : userId + SESSION_SUFFIX;
        redisTemplate.opsForValue().set(TOKEN_KEY + tokenHash, value, ttl);
        redisTemplate.opsForSet().add(USER_KEY + userId, tokenHash);
        redisTemplate.expire(USER_KEY + userId, ttl);
    }

    /** 조회와 삭제를 GETDEL 한 번에 함. 같은 토큰으로 동시에 두 번 와도 한 쪽만 userId를 받음 */
    public Optional<RefreshTokenOwner> getAndDelete(String tokenHash) {
        Optional<RefreshTokenOwner> owner =
                Optional.ofNullable(redisTemplate.opsForValue().getAndDelete(TOKEN_KEY + tokenHash))
                        .map(RefreshTokenRepository::toOwner);
        owner.ifPresent(found -> redisTemplate.opsForSet().remove(USER_KEY + found.userId(), tokenHash));
        return owner;
    }

    private static RefreshTokenOwner toOwner(String value) {
        boolean session = value.endsWith(SESSION_SUFFIX);
        String userId = session ? value.substring(0, value.length() - SESSION_SUFFIX.length()) : value;
        return new RefreshTokenOwner(UUID.fromString(userId), !session);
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
        }
        redisTemplate.delete(USER_KEY + userId);
    }
}
