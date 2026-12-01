package com.jevexplore.server.global.config;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.global.config.SearchHistoryDataSourceConfig.SearchHistoryDataSourceHolder;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 질문 기록 전용 HikariCP 풀(#92) 격리·포화 타임아웃 통합 검증.
 * 공용 풀과 별도 트랜잭션 경계에서 동작하므로 @Transactional 없이 직접 정리한다.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "spring.datasource.hikari.maximum-pool-size=2",
        "spring.datasource.hikari.connection-timeout=10000",
        "app.search.history-pool.enabled=true",
        "app.search.history-pool.maximum-pool-size=1",
        "app.search.history-pool.minimum-idle=0",
        "app.search.history-pool.connection-timeout-ms=400"
})
class SearchHistoryDataSourceConfigTest {

    @Autowired
    private DataSource sharedDataSource;

    @Autowired
    @Qualifier(SearchHistoryDataSourceConfig.HOLDER)
    private SearchHistoryDataSourceHolder historyHolder;

    @Autowired
    private QuestionHistoryRepository questionHistoryRepository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private AppUser user;

    @BeforeEach
    void setUp() {
        String loginId = "history-pool-" + UUID.randomUUID().toString().substring(0, 8);
        user = appUserRepository.saveAndFlush(AppUser.create(loginId, "unused-hash", "풀 테스트", UserRole.USER));
    }

    @AfterEach
    void tearDown() {
        if (user != null) {
            jdbcTemplate.update("DELETE FROM search.query_history WHERE user_id = ?", user.getUserId());
            appUserRepository.deleteById(user.getUserId());
        }
    }

    @Test
    void 전용_풀은_공용_풀과_분리되어_설정값이_적용된다() {
        assertThat(historyHolder.isDedicated()).isTrue();
        assertThat(historyHolder.dataSource()).isNotSameAs(sharedDataSource);
        assertThat(historyHolder.dataSource()).isInstanceOf(HikariDataSource.class);

        HikariDataSource dedicated = (HikariDataSource) historyHolder.dataSource();
        assertThat(dedicated.getPoolName()).isEqualTo("search-history-hikari");
        assertThat(dedicated.getMaximumPoolSize()).isEqualTo(1);
        assertThat(dedicated.getMinimumIdle()).isEqualTo(0);
        assertThat(dedicated.getConnectionTimeout()).isEqualTo(400L);
    }

    @Test
    void 공용_풀이_꽉_차도_질문_기록_저장은_전용_풀로_즉시_성공한다() throws Exception {
        List<Connection> held = new ArrayList<>();
        try {
            // 공용 풀(max 2)의 모든 커넥션을 점유
            held.add(sharedDataSource.getConnection());
            held.add(sharedDataSource.getConnection());

            long startNanos = System.nanoTime();
            UUID historyId = questionHistoryRepository.create(user.getUserId(), "공용 풀 포화 중 질문", 5);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

            assertThat(historyId).isNotNull();
            assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
        } finally {
            for (Connection conn : held) {
                conn.close();
            }
        }
    }

    @Test
    void 전용_풀이_꽉_차면_공용_대기시간_10초를_기다리지_않고_짧게_실패한다() throws Exception {
        try (Connection held = historyHolder.dataSource().getConnection()) {
            assertThat(held.isValid(1)).isTrue();

            long startNanos = System.nanoTime();
            assertThatThrownBy(() -> questionHistoryRepository.create(user.getUserId(), "전용 풀 포화 중 질문", 1))
                    .isInstanceOf(DataAccessException.class);
            Duration elapsed = Duration.ofNanos(System.nanoTime() - startNanos);

            // connection-timeout-ms=400이므로 2초 이내에 빠르게 실패해야 함 (공용 10초 대기 방지)
            assertThat(elapsed).isLessThan(Duration.ofSeconds(2));
        }
    }

    @Test
    void 잘못된_풀_설정은_시작_검증에서_거절한다() {
        assertThatThrownBy(() -> SearchHistoryDataSourceConfig.validatePoolSettings(0, 0, 1500))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SearchHistoryDataSourceConfig.validatePoolSettings(2, -1, 1500))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SearchHistoryDataSourceConfig.validatePoolSettings(2, 3, 1500))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SearchHistoryDataSourceConfig.validatePoolSettings(2, 0, 100))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
