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

    /**
     * 두 한도를 먼저 보고, 둘 다 남았을 때만 두 횟수를 올림 (한 번에 처리해서 동시 요청도 한도를 못 넘음).
     * 막힌 요청은 안 셈. 세면 한쪽 차단 중에 다른 쪽 횟수까지 깎여서 차단이 겹쳐 길어짐.
     * 첫 시도 때만 TTL을 걸어서 뒤 시도가 차단을 늘리지 않음.
     * 반환: 0 통과, 1 아이디 + IP 한도, 2 아이디 한도. 통과일 때 두 번째 값부터 올린 뒤 횟수
     */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> ACQUIRE = RedisScript.of("""
            local ipCount = tonumber(redis.call('GET', KEYS[1]) or '0')
            local accountCount = tonumber(redis.call('GET', KEYS[2]) or '0')
            if ipCount >= tonumber(ARGV[1]) then
                return {1}
            end
            if accountCount >= tonumber(ARGV[2]) then
                return {2}
            end
            local counts = {0}
            for _, key in ipairs(KEYS) do
                local count = redis.call('INCR', key)
                if count == 1 then
                    redis.call('PEXPIRE', key, ARGV[3])
                end
                table.insert(counts, count)
            end
            return counts
            """, List.class);

    private final StringRedisTemplate redisTemplate;

    public enum Result { ALLOWED, IP_LIMITED, ACCOUNT_LIMITED }

    /** 통과면 두 횟수를 올린 뒤 결과. ipCount, accountCount는 통과일 때만 의미 있음 */
    public record Acquired(Result result, long ipCount, long accountCount) {
    }

    public Acquired acquire(String ipKeyHash, String accountKeyHash, int maxPerIp, int maxPerAccount,
                            Duration window) {
        List<?> reply = redisTemplate.execute(ACQUIRE, List.of(KEY + ipKeyHash, KEY + accountKeyHash),
                String.valueOf(maxPerIp), String.valueOf(maxPerAccount), String.valueOf(window.toMillis()));
        long code = reply == null || reply.isEmpty() ? 0 : toLong(reply.get(0));
        if (code == 1) {
            return new Acquired(Result.IP_LIMITED, 0, 0);
        }
        if (code == 2) {
            return new Acquired(Result.ACCOUNT_LIMITED, 0, 0);
        }
        return new Acquired(Result.ALLOWED, toLong(reply.get(1)), toLong(reply.get(2)));
    }

    /** 두 횟수를 DEL 한 번에 지움. 따로 지우면 그 사이에 온 시도가 한쪽에만 남음 */
    public void deleteBoth(String ipKeyHash, String accountKeyHash) {
        redisTemplate.delete(List.of(KEY + ipKeyHash, KEY + accountKeyHash));
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : Long.parseLong(String.valueOf(value));
    }
}
