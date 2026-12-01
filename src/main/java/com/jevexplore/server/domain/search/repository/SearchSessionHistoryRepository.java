package com.jevexplore.server.domain.search.repository;

import com.jevexplore.server.global.config.SearchHistoryRedisConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * 검색 에이전트 sessionId → 질문 기록 ID (Redis). 이어 묻기·되묻기 답이 어느 기록에 붙을지 서버가 정함.
 * 프론트가 보낸 기록 ID를 믿으면 같은 사람의 다른 검색 기록에 섞일 수 있어서 (#81). DB 칸을 늘리지 않으려고 Redis에 둠
 * - 키 search:session-history:{sessionId}, 값 {userId}:{historyId}:{step}. 값에 userId를 넣어서 남의 세션이면 못 찾음.
 *   step은 그 세션이 시작된 기록 단계 (HistoryLink)
 * - TTL이 지나면(에이전트 세션도 끝났을 때쯤) 그 세션에서 이어 물으면 새 기록이 생김
 * - Redis는 SearchHistoryRedisConfig가 정함 (SEARCH_HISTORY_REDIS_HOST를 주면 로그인용과 따로)
 * - 저장 실패: 검색은 이미 끝났으니 실패로 주지 않음. 경고만 남기고 다음 이어 묻기가 새 기록이 됨
 * - 조회 실패: 예외를 그대로 올림. '연결 없음'으로 보면 이어 묻기가 새 기록으로 갈라져서, 서비스가 그 질문은 기록 없이 결과만 줌
 */
@Slf4j
@Repository
public class SearchSessionHistoryRepository {

    private static final String KEY = "search:session-history:";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public SearchSessionHistoryRepository(@Qualifier(SearchHistoryRedisConfig.TEMPLATE) StringRedisTemplate redisTemplate,
                                          @Value("${app.search.session-history-ttl:24h}") Duration ttl) {
        // 0이나 음수면 Redis가 저장을 거부하는데 저장 예외는 삼켜서, 조용히 이어 묻기가 새 기록으로 갈라짐. 시작할 때 막음
        if (ttl == null || ttl.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("app.search.session-history-ttl은 1ms 이상이어야 합니다");
        }
        this.redisTemplate = redisTemplate;
        this.ttl = ttl;
    }

    /** 저장했으면 true. 실패하면 경고만 남기고 false (검색 결과는 그대로 주고, 다시 열기는 503) */
    public boolean save(String sessionId, UUID userId, HistoryLink link) {
        try {
            redisTemplate.opsForValue().set(KEY + sessionId, userId + ":" + link.historyId() + ":" + link.step(), ttl);
            return true;
        } catch (DataAccessException e) {
            // 세션 ID, 질문은 안 남김
            log.warn("검색 세션 → 질문 기록 연결 저장 실패: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 그 세션이 이 사람 것일 때만 기록 ID. 모르는 세션, 남의 세션, 값이 깨졌으면 empty.
     * Redis 조회 자체가 실패하면 DataAccessException (empty와 구분해야 해서).
     * 세션 ID가 비었으면(공백만 포함) Redis를 안 봄: 새 질문인데 Redis가 끊겨 있으면 예외로 기록이 빠지지 않게
     */
    public Optional<HistoryLink> find(String sessionId, UUID userId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }
        String value = redisTemplate.opsForValue().get(KEY + sessionId);
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(":", -1);
        if (parts.length != 3 || !parts[0].equals(userId.toString())) {
            return Optional.empty();
        }
        try {
            return Optional.of(new HistoryLink(UUID.fromString(parts[1]), Integer.parseInt(parts[2])));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
