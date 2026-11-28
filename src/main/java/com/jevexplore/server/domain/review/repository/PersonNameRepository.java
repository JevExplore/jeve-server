package com.jevexplore.server.domain.review.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 검토 카드의 person_id로 이름 찾기 (identity.person). 인재 테이블은 정규화 쪽이 채우고 JPA 엔티티가 없어서 조회만 JDBC로
 */
@Repository
public class PersonNameRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    /**
     * 이름 조회 전용 템플릿에 짧은 쿼리 제한 시간. 결정은 이미 저장된 뒤라 잠금 등으로 조회가 길어져서
     * 응답이 끊기면 재시도가 409가 됨. 시간 넘기면 예외 → 호출부가 이름만 null로 줌
     */
    public PersonNameRepository(DataSource dataSource,
                                @Value("${app.review.person-name-query-timeout-seconds:2}") int timeoutSeconds) {
        JdbcTemplate lookupTemplate = new JdbcTemplate(dataSource);
        lookupTemplate.setQueryTimeout(timeoutSeconds);
        this.jdbcTemplate = new NamedParameterJdbcTemplate(lookupTemplate);
    }

    /** 없는 사람은 결과에 없음. 빈 목록이면 쿼리 안 함 */
    public Map<String, String> findNames(Collection<String> personIds) {
        Map<String, String> names = new HashMap<>();
        if (personIds.isEmpty()) {
            return names;
        }
        jdbcTemplate.query("SELECT person_id, person_name FROM identity.person WHERE person_id IN (:ids)",
                Map.of("ids", personIds),
                rs -> {
                    names.put(rs.getString("person_id"), rs.getString("person_name"));
                });
        return names;
    }
}
