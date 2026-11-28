package com.jevexplore.server.domain.auth.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;

/**
 * 로그인 시도 횟수. auth:login-attempt:{hash} → 횟수 (TTL = 처음 시도부터 window).
 * 키는 아이디 + IP의 SHA-256이라 Redis에 아이디, IP 원문이 안 남음
 */
@Repository
@RequiredArgsConstructor
public class LoginAttemptRepository {

    private static final String KEY = "auth:login-attempt:";

    private final StringRedisTemplate redisTemplate;

    /** 횟수를 1 올리고 올린 값을 돌려줌. 처음 시도면 TTL을 걸고, 뒤 시도는 TTL을 늘리지 않음 */
    public long increment(String keyHash, Duration window) {
        String key = KEY + keyHash;
        Long count = redisTemplate.opsForValue().increment(key);
        long current = count == null ? 1 : count;
        // INCR 뒤 EXPIRE 전에 끊겨서 TTL 없이 남은 키도 여기서 다시 걸어 줌 (영원히 막히지 않게)
        if (current == 1 || Long.valueOf(-1).equals(redisTemplate.getExpire(key))) {
            redisTemplate.expire(key, window);
        }
        return current;
    }

    public void delete(String keyHash) {
        redisTemplate.delete(KEY + keyHash);
    }
}
