package com.jevexplore.server.global.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * 질문 기록(search.query_history) 전용 작은 HikariCP 풀 (#92).
 *
 * 질문 기록 저장은 실패해도 검색 결과를 그대로 돌려주는 부가 기능이다.
 * 공용 Hikari 풀을 같이 쓰면 풀이 꽉 찼을 때 커넥션 대기(dev 10초)만큼 검색 응답이 늦어지므로,
 * 기록 전용 풀(기본 최대 2, 최소 유지 0, 대기 1.5초)로 분리해 짧게 끊는다.
 * 현재는 QuestionHistoryRepository의 질문 기록 API 전체(저장·목록·수정·삭제·다시 열기)가 이 풀을 공유하며,
 * 조회 트래픽이 커지면 저장(create/appendFollowup)만 전용 풀로 분리할 수 있다.
 *
 * javax.sql.DataSource 빈을 직접 등록하지 않고 {@link SearchHistoryDataSourceHolder}로 감싸
 * Spring Boot의 기본 DataSource·JPA·Flyway 자동 설정에 개입하지 않는다.
 */
@Configuration
public class SearchHistoryDataSourceConfig {

    public static final String HOLDER = "searchHistoryDataSourceHolder";
    private static final long MIN_CONNECTION_TIMEOUT_MS = 250L;
    private static final long IDLE_TIMEOUT_MS = 60_000L;

    // 인물 상세의 부가 프로필 조회도 이 풀을 써서 공용 커넥션 대기로 그래프 응답이 늦어지지 않게 한다.
    @Bean(name = HOLDER, defaultCandidate = false, destroyMethod = "close")
    SearchHistoryDataSourceHolder searchHistoryDataSourceHolder(
            DataSource sharedDataSource,
            @Value("${app.search.history-pool.enabled:true}") boolean enabled,
            @Value("${app.search.history-pool.maximum-pool-size:2}") int maxPoolSize,
            @Value("${app.search.history-pool.minimum-idle:0}") int minIdle,
            @Value("${app.search.history-pool.connection-timeout-ms:1500}") long connectionTimeoutMs,
            @Value("${spring.datasource.url:}") String jdbcUrl,
            @Value("${spring.datasource.username:}") String username,
            @Value("${spring.datasource.password:}") String password,
            @Value("${spring.datasource.driver-class-name:}") String driverClassName) {
        if (!enabled) {
            return new SearchHistoryDataSourceHolder(sharedDataSource, false);
        }
        validatePoolSettings(maxPoolSize, minIdle, connectionTimeoutMs);
        HikariConfig config = new HikariConfig();
        config.setPoolName("search-history-hikari");
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        if (!driverClassName.isBlank()) {
            config.setDriverClassName(driverClassName);
        }
        config.setMaximumPoolSize(maxPoolSize);
        config.setMinimumIdle(minIdle);
        config.setConnectionTimeout(connectionTimeoutMs);
        config.setIdleTimeout(IDLE_TIMEOUT_MS);
        return new SearchHistoryDataSourceHolder(new HikariDataSource(config), true);
    }

    static void validatePoolSettings(int maxPoolSize, int minIdle, long connectionTimeoutMs) {
        if (maxPoolSize < 1) {
            throw new IllegalArgumentException("app.search.history-pool.maximum-pool-size는 1 이상이어야 합니다");
        }
        if (minIdle < 0 || minIdle > maxPoolSize) {
            throw new IllegalArgumentException("app.search.history-pool.minimum-idle은 0 이상 maximum-pool-size 이하여야 합니다");
        }
        if (connectionTimeoutMs < MIN_CONNECTION_TIMEOUT_MS) {
            throw new IllegalArgumentException("app.search.history-pool.connection-timeout-ms는 250ms 이상이어야 합니다");
        }
    }

    /** 전용 HikariDataSource 수명 주기 관리용 래퍼(DataSource 타입을 노출하지 않음) */
    public static final class SearchHistoryDataSourceHolder implements AutoCloseable {

        private final DataSource dataSource;
        private final boolean owned;

        public SearchHistoryDataSourceHolder(DataSource dataSource, boolean owned) {
            this.dataSource = dataSource;
            this.owned = owned;
        }

        public DataSource dataSource() {
            return dataSource;
        }

        public boolean isDedicated() {
            return owned;
        }

        @Override
        public void close() {
            if (owned && dataSource instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception ignored) {
                    // 종료 시점 정리 예외는 무시
                }
            }
        }
    }
}
