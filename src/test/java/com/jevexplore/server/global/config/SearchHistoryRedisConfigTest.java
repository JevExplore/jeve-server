package com.jevexplore.server.global.config;

import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** SEARCH_HISTORY_REDIS_HOST를 주면 세션 → 기록 연결이 로그인용 Redis가 아닌 쪽에 저장됨 (#81) */
@SpringBootTest(properties = {
        "app.search.history-redis.host=localhost",
        "app.search.history-redis.port=${spring.data.redis.port:6379}",
        "app.search.history-redis.database=14"
})
class SearchHistoryRedisConfigTest {

    @Autowired
    SearchSessionHistoryRepository sessionHistory;

    @Autowired
    StringRedisTemplate shared;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier(SearchHistoryRedisConfig.TEMPLATE)
    StringRedisTemplate separate;

    private final String sessionId = "config-test-" + UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        separate.delete("search:session-history:" + sessionId);
    }

    @Test
    void 전용_Redis를_주면_로그인용_Redis에_안_남는다() {
        UUID userId = UUID.randomUUID();
        UUID historyId = UUID.randomUUID();

        sessionHistory.save(sessionId, userId, new HistoryLink(historyId, 1));

        assertThat(sessionHistory.find(sessionId, userId)).contains(new HistoryLink(historyId, 1));
        assertThat(separate.hasKey("search:session-history:" + sessionId)).isTrue();
        assertThat(shared.hasKey("search:session-history:" + sessionId)).isFalse();
    }
}
