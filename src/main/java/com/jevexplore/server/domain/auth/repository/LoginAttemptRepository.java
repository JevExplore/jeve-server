package com.jevexplore.server.domain.auth.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;

/**
 * 로그인 시도 횟수. auth:login-attempt:{hash} → 횟수 (TTL = 처음 시도부터 window).
 * 키는 SHA-256이라 Redis에 아이디, IP 원문이 안 남음
 */
@Repository
@RequiredArgsConstructor
public class LoginAttemptRepository {

    private static final String KEY = "auth:login-attempt:";

    /** INCR과 첫 PEXPIRE를 한 번에. 따로 보내면 그 사이에 끊겼을 때 TTL 없는 키가 남음 */
    private static final RedisScript<Long> INCREMENT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /** 횟수를 1 올리고 올린 값을 돌려줌. TTL은 처음 시도 때만 걸고 뒤 시도는 늘리지 않음 */
    public long increment(String keyHash, Duration window) {
        Long count = redisTemplate.execute(INCREMENT, List.of(KEY + keyHash), String.valueOf(window.toMillis()));
        return count == null ? 1 : count;
    }

    public void delete(String keyHash) {
        redisTemplate.delete(KEY + keyHash);
    }
}
