package com.jevexplore.server.domain.master.repository;

import com.jevexplore.server.domain.master.dto.ClientOptionResponse;
import com.jevexplore.server.domain.master.dto.MasterEntryResponse;
import com.jevexplore.server.domain.master.dto.MasterType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * master.* 여섯 테이블을 한 모양(type, code, name, category, alias_count)으로 읽음. 읽기만.
 * 검색은 코드·이름·다른 이름(표시 이름, 약어, 한글 이름, 전체 이름)에 대소문자 없이 포함
 */
@Repository
public class MasterQueryRepository {

    /**
     * 종류별로 한 모양. 정렬용 type_order는 client 탭 순서.
     * has_alias: 별칭 사전이 있는 종류(client, tech, role)면 true. 별칭 수는 목록 쿼리에서 고른 페이지에만 붙임 (개수 쿼리는 사전을 안 읽게)
     */
    private static final String ENTRIES = """
            WITH entries AS (
                SELECT 'client' AS type, 1 AS type_order, c.client_id AS code, c.display_name AS name,
                       COALESCE(d.name, '') AS category, true AS has_alias,
                       ARRAY[c.client_id, c.name, c.display_name, c.abbr]::text[] AS search_fields
                  FROM master.client c
                  LEFT JOIN master.domain d ON d.domain_id = c.domain_id
                UNION ALL
                SELECT 'project', 2, p.project_id, p.name,
                       concat_ws(' · ', c.display_name,
                                 to_char(p.contract_start, 'YYYY.MM') || ' – ' || to_char(p.contract_end, 'YYYY.MM')),
                       false, ARRAY[p.project_id, p.name, c.display_name]::text[]
                  FROM master.project p
                  LEFT JOIN master.client c ON c.client_id = p.client_id
                UNION ALL
                SELECT 'tech', 3, t.tech_id, t.name, t.category, true, ARRAY[t.tech_id, t.name, t.category]::text[]
                  FROM master.tech t
                UNION ALL
                SELECT 'role', 4, r.role_id, r.name, r.role_group, true,
                       ARRAY[r.role_id, r.name, r.full_name, r.ko_name, r.role_group]::text[]
                  FROM master.role r
                UNION ALL
                SELECT 'domain', 5, d.domain_id, d.name, '', false, ARRAY[d.domain_id, d.name]::text[]
                  FROM master.domain d
                UNION ALL
                SELECT 'program', 6, g.program_id, g.name, concat_ws(' · ', c.display_name, g.type), false,
                       ARRAY[g.program_id, g.name, c.display_name]::text[]
                  FROM master.program g
                  LEFT JOIN master.client c ON c.client_id = g.client_id
            ), matched AS (
                SELECT * FROM entries
                 -- 칸마다 따로 봄 (이어 붙이면 'SZQ1 ZQ마스터'처럼 두 칸에 걸친 검색어도 걸림).
                 -- strpos라 %, _도 글자 그대로
                 WHERE CAST(:query AS text) IS NULL
                    OR EXISTS (SELECT 1 FROM unnest(search_fields) AS field(value)
                                WHERE strpos(lower(field.value), lower(CAST(:query AS text))) > 0)
            )
            """;

    /**
     * 고른 페이지 행의 별칭 수. 규칙마다 최신 revision만 보고 그게 active인 것.
     * 대상 코드는 규칙 종류에 맞는 칸에서 읽음 (COALESCE로 읽으면 tech 규칙에 client_id까지 차 있을 때 엉뚱한 코드가 됨).
     * 코드는 테이블 안에서만 고유해서 종류까지 같이 맞춤
     */
    private static final String PAGE_WITH_ALIAS = """
            , paged AS (
                SELECT type, type_order, code, name, category, has_alias FROM matched
                 WHERE CAST(:type AS text) IS NULL OR type = :type
                 ORDER BY type_order, code
                 OFFSET :offset LIMIT :limit
            ), latest AS (
                -- 최신 revision인지는 대상과 상관없이 봐야 함 (대상을 먼저 거르면 다른 코드로 옮긴 규칙의 예전 revision이 셈에 들어감)
                SELECT v.rule_id, v.status, v.entity_type,
                       CASE v.entity_type WHEN 'client' THEN v.client_id WHEN 'tech' THEN v.tech_id
                                          WHEN 'role' THEN v.role_id END AS target
                  FROM dictionary.rule_version v
                 WHERE (v.entity_type, CASE v.entity_type WHEN 'client' THEN v.client_id WHEN 'tech' THEN v.tech_id
                                                         WHEN 'role' THEN v.role_id END)
                       IN (SELECT type, code FROM paged WHERE has_alias)
                   AND NOT EXISTS (SELECT 1 FROM dictionary.rule_version newer
                                    WHERE newer.rule_id = v.rule_id AND newer.revision > v.revision)
            ), alias_counts AS (
                -- 한 번만 묶어서 페이지에 붙임 (행마다 서브쿼리면 rule_version을 행 수만큼 읽을 수 있음)
                SELECT entity_type, target, CAST(COUNT(*) AS int) AS alias_count
                  FROM latest
                 WHERE status = 'active'
                 GROUP BY entity_type, target
            )
            SELECT p.type, p.code, p.name, p.category,
                   CASE WHEN p.has_alias THEN COALESCE(a.alias_count, 0) END AS alias_count
              FROM paged p
              LEFT JOIN alias_counts a ON a.entity_type = p.type AND a.target = p.code
             ORDER BY p.type_order, p.code
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public MasterQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MasterEntryResponse> find(MasterType type, String query, long offset, int limit) {
        return jdbc.query(ENTRIES + PAGE_WITH_ALIAS, params(type, query).addValue("offset", offset).addValue("limit", limit),
                (rs, i) -> new MasterEntryResponse(
                        MasterType.from(rs.getString("type")).orElseThrow(),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("category"),
                        (Integer) rs.getObject("alias_count", Integer.class)));
    }

    /**
     * 마스터 한 줄을 목록과 같은 모양으로 (#150, 추가 응답용). 별칭 수는 별칭 사전이 있는 종류면 0, 아니면 null
     * (방금 만든 코드라 가리키는 별칭이 없음)
     */
    public Optional<MasterEntryResponse> findEntry(MasterType type, String code) {
        return jdbc.query(ENTRIES + "SELECT type, code, name, category, has_alias FROM matched WHERE type = :type AND code = :code",
                params(type, null).addValue("code", code),
                (rs, i) -> new MasterEntryResponse(
                        MasterType.from(rs.getString("type")).orElseThrow(),
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("category"),
                        rs.getBoolean("has_alias") ? 0 : null)).stream().findFirst();
    }

    /** 고객사 필터 목록 (#88). 이름 순, 같은 이름이면 코드 순 */
    public List<ClientOptionResponse> findClientOptions() {
        return jdbc.query("SELECT client_id, display_name FROM master.client ORDER BY display_name, client_id",
                (rs, i) -> new ClientOptionResponse(rs.getString("client_id"), rs.getString("display_name")));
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
