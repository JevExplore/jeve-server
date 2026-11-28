package com.jevexplore.server.domain.master.repository;

import com.jevexplore.server.domain.master.dto.MasterEntryResponse;
import com.jevexplore.server.domain.master.dto.MasterType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * master.* 여섯 테이블을 한 모양(type, code, name, category, alias_count)으로 읽음. 읽기만.
 * 검색은 코드·이름·다른 이름(표시 이름, 약어, 한글 이름, 전체 이름)에 대소문자 없이 포함
 */
@Repository
public class MasterQueryRepository {

    /** 종류별로 한 모양. 정렬용 type_order는 client 탭 순서 */
    private static final String ENTRIES = """
            WITH alias AS (
                -- 규칙마다 최신 revision만 보고 그게 active인 별칭 수
                -- 코드는 테이블 안에서만 고유해서 종류(entity_type)까지 같이 묶음
                SELECT entity_type, target, CAST(COUNT(*) AS int) AS alias_count FROM (
                    SELECT DISTINCT ON (rule_id) rule_id, status, entity_type,
                           COALESCE(client_id, tech_id, role_id) AS target
                      FROM dictionary.rule_version
                     ORDER BY rule_id, revision DESC
                ) latest
                 WHERE status = 'active' AND target IS NOT NULL
                 GROUP BY entity_type, target
            ), entries AS (
                SELECT 'client' AS type, 1 AS type_order, c.client_id AS code, c.display_name AS name,
                       COALESCE(d.name, '') AS category, COALESCE(a.alias_count, 0) AS alias_count,
                       concat_ws(' ', c.client_id, c.name, c.display_name, c.abbr) AS search_text
                  FROM master.client c
                  LEFT JOIN master.domain d ON d.domain_id = c.domain_id
                  LEFT JOIN alias a ON a.entity_type = 'client' AND a.target = c.client_id
                UNION ALL
                SELECT 'project', 2, p.project_id, p.name,
                       concat_ws(' · ', c.display_name,
                                 to_char(p.contract_start, 'YYYY.MM') || ' – ' || to_char(p.contract_end, 'YYYY.MM')),
                       NULL, concat_ws(' ', p.project_id, p.name, c.display_name)
                  FROM master.project p
                  LEFT JOIN master.client c ON c.client_id = p.client_id
                UNION ALL
                SELECT 'tech', 3, t.tech_id, t.name, t.category, COALESCE(a.alias_count, 0),
                       concat_ws(' ', t.tech_id, t.name, t.category)
                  FROM master.tech t
                  LEFT JOIN alias a ON a.entity_type = 'tech' AND a.target = t.tech_id
                UNION ALL
                SELECT 'role', 4, r.role_id, r.name, r.role_group, COALESCE(a.alias_count, 0),
                       concat_ws(' ', r.role_id, r.name, r.full_name, r.ko_name, r.role_group)
                  FROM master.role r
                  LEFT JOIN alias a ON a.entity_type = 'role' AND a.target = r.role_id
                UNION ALL
                SELECT 'domain', 5, d.domain_id, d.name, '', NULL, concat_ws(' ', d.domain_id, d.name)
                  FROM master.domain d
                UNION ALL
                SELECT 'program', 6, g.program_id, g.name, concat_ws(' · ', c.display_name, g.type), NULL,
                       concat_ws(' ', g.program_id, g.name, c.display_name)
                  FROM master.program g
                  LEFT JOIN master.client c ON c.client_id = g.client_id
            ), matched AS (
                SELECT * FROM entries
                 WHERE CAST(:query AS text) IS NULL
                    OR search_text ILIKE '%' || replace(replace(replace(CAST(:query AS text), '\\', '\\\\'), '%', '\\%'), '_', '\\_') || '%'
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public MasterQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MasterEntryResponse> find(MasterType type, String query, long offset, int limit) {
        return jdbc.query(ENTRIES + """
                SELECT type, code, name, category, alias_count FROM matched
                 WHERE CAST(:type AS text) IS NULL OR type = :type
                 ORDER BY type_order, code
                 OFFSET :offset LIMIT :limit
                """, params(type, query).addValue("offset", offset).addValue("limit", limit),
                (rs, i) -> new MasterEntryResponse(
                        MasterType.from(rs.getString("type")).orElseThrow(),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("category"),
                        (Integer) rs.getObject("alias_count", Integer.class)));
    }

    /** 검색어에 맞는 종류별 개수. 0개인 종류도 0으로 채움 */
    public Map<String, Long> countByType(String query) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (MasterType type : MasterType.values()) {
            counts.put(type.value(), 0L);
        }
        jdbc.query(ENTRIES + "SELECT type, COUNT(*) AS n FROM matched GROUP BY type",
                params(null, query),
                rs -> {
                    counts.put(rs.getString("type"), rs.getLong("n"));
                });
        return counts;
    }

    private static MapSqlParameterSource params(MasterType type, String query) {
        return new MapSqlParameterSource()
                .addValue("type", type == null ? null : type.value())
                .addValue("query", query);
    }
}
