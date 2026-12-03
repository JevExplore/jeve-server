package com.jevexplore.server.domain.review.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 검토 카드 lastDecision.actor(userId)로 관리자 이름 찾기 (auth.app_user.display_name).
 * PersonNameRepository와 같은 짧은 쿼리 제한 시간을 둠
 */
@Repository
public class ActorNameRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    /**
     * 이름 조회 전용 템플릿에 짧은 쿼리 제한 시간 (목록·열기). 잠금 등으로 조회가 길어지면 예외 → 호출부가 이름만 null로 줌
     */
    public ActorNameRepository(DataSource dataSource,
                               @Value("${app.review.person-name-query-timeout-seconds}") int timeoutSeconds) {
        // 0이면 JDBC 제한이 풀리고 음수는 의미가 없어서 시작할 때 막음
        if (timeoutSeconds < 1) {
            throw new IllegalArgumentException("app.review.person-name-query-timeout-seconds는 1 이상이어야 합니다");
        }
        JdbcTemplate lookupTemplate = new JdbcTemplate(dataSource);
        lookupTemplate.setQueryTimeout(timeoutSeconds);
        this.jdbcTemplate = new NamedParameterJdbcTemplate(lookupTemplate);
    }

    /**
     * 없는 계정은 결과에 없음. 빈 목록이면 쿼리 안 함.
     * 과거 결정 기록이라 비활성(is_active = false) 계정도 이름을 돌려줌
     */
    public Map<UUID, String> findNames(Collection<UUID> userIds) {
        Map<UUID, String> names = new HashMap<>();
        if (userIds.isEmpty()) {
            return names;
        }
        jdbcTemplate.query("SELECT user_id, display_name FROM auth.app_user WHERE user_id IN (:ids)",
                Map.of("ids", userIds),
                rs -> {
                    names.put(rs.getObject("user_id", UUID.class), rs.getString("display_name"));
                });
        return names;
    }

    /**
     * 처리 내역 검색어로 처리자 찾기 (#139). 표시 이름·로그인 아이디에 검색어가 들어간 계정 userId, 최대 limit개.
     * LIKE 특수문자(%, _, \)는 글자로 봄
     */
    public List<String> findIdsByName(String query, int limit) {
        String escaped = query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return jdbcTemplate.queryForList(
                "SELECT user_id::text FROM auth.app_user "
                        + "WHERE display_name ILIKE :pattern ESCAPE '\\' OR login_id ILIKE :pattern ESCAPE '\\' "
                        + "ORDER BY user_id LIMIT :limit",
                Map.of("pattern", "%" + escaped + "%", "limit", limit),
                String.class);
    }
}
