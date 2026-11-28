package com.jevexplore.server.domain.review.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * 검토 카드의 person_id로 이름 찾기 (identity.person). 인재 테이블은 정규화 쪽이 채우고 JPA 엔티티가 없어서 조회만 JDBC로
 */
@Repository
@RequiredArgsConstructor
public class PersonNameRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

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
