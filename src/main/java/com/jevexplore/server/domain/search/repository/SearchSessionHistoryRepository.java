package com.jevexplore.server.domain.search.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * 검색 에이전트 sessionId → 질문 기록 ID (Redis). 이어 묻기·되묻기 답이 어느 기록에 붙을지 서버가 정함.
 * 프론트가 보낸 기록 ID를 믿으면 같은 사람의 다른 검색 기록에 섞일 수 있어서 (#81). DB 칸을 늘리지 않으려고 Redis에 둠
 * - 키 search:session-history:{sessionId}, 값 {userId}:{historyId}. 값에 userId를 넣어서 남의 세션이면 못 찾음
 * - TTL이 지나면(에이전트 세션도 끝났을 때쯤) 그 세션에서 이어 물으면 새 기록이 생김
 */
@Repository
public class SearchSessionHistoryRepository {

    private static final String KEY = "search:session-history:";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public SearchSessionHistoryRepository(StringRedisTemplate redisTemplate,
                                          @Value("${app.search.session-history-ttl:24h}") Duration ttl) {
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
    }

    public void save(String sessionId, UUID userId, UUID historyId) {
        redisTemplate.opsForValue().set(KEY + sessionId, userId + ":" + historyId, ttl);
    }

    /** 그 세션이 이 사람 것일 때만 기록 ID. 모르는 세션, 남의 세션, 값이 깨졌으면 empty */
    public Optional<UUID> find(String sessionId, UUID userId) {
        if (sessionId == null) {
            return Optional.empty();
        }
        String value = redisTemplate.opsForValue().get(KEY + sessionId);
        if (value == null) {
            return Optional.empty();
        }
        int split = value.indexOf(':');
        if (split < 0 || !value.substring(0, split).equals(userId.toString())) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.substring(split + 1)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
