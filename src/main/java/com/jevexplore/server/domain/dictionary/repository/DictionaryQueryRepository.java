package com.jevexplore.server.domain.dictionary.repository;

import com.jevexplore.server.domain.dictionary.dto.DictionaryEntryResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * dictionary.rule_version을 (종류, 마스터 코드)별 활성 별칭으로 묶어 읽음. 읽기만.
 * 별칭을 세는 기준은 마스터 조회(MasterQueryRepository)의 aliasCount와 같음: 규칙마다 최신 revision만 보고 그게 active인 것
 */
@Repository
public class DictionaryQueryRepository {

    /**
     * 활성 별칭이 하나라도 있는 (종류, 코드)만 나옴. 별칭이 없는 마스터는 마스터 조회(aliasCount 0)에서 봄.
     * 별칭은 원래 표기(alias_text, V6)를 보여 주고 비어 있거나 공백뿐이면 조회 키(alias_key)로.
     * 검색은 코드·이름·별칭(표기와 키 둘 다) 칸마다 대소문자 없이 포함 (strpos라 %, _도 글자 그대로)
     */
    private static final String ENTRIES = """
            WITH latest AS (
                -- 최신 revision인지는 상태와 상관없이 봐야 함 (active만 먼저 거르면 끈 규칙의 예전 active revision이 살아남)
                SELECT v.entity_type AS type,
                       CASE v.entity_type WHEN 'client' THEN v.client_id WHEN 'tech' THEN v.tech_id
                                          WHEN 'role' THEN v.role_id END AS code,
                       v.alias_key, COALESCE(NULLIF(btrim(v.alias_text), ''), v.alias_key) AS alias_shown, v.status
                  FROM dictionary.rule_version v
                 WHERE v.entity_type IN ('client', 'tech', 'role')
                   AND NOT EXISTS (SELECT 1 FROM dictionary.rule_version newer
                                    WHERE newer.rule_id = v.rule_id AND newer.revision > v.revision)
            ), grouped AS (
                -- 코드는 종류 안에서만 고유라 종류까지 같이 묶음. 같은 표기 규칙이 둘이어도 별칭은 하나로.
                -- 별칭 순서는 DB 정렬 규칙(공백을 무시하는 로캘 등)에 안 흔들리게 글자 코드 순.
                -- keys는 검색용 (표기와 키의 공백이 달라도 키로 찾게)
                SELECT type, code,
                       array_agg(DISTINCT alias_shown COLLATE "C" ORDER BY alias_shown COLLATE "C") AS aliases,
                       array_agg(alias_key) AS alias_keys
                  FROM latest
                 WHERE status = 'active' AND code IS NOT NULL
                 GROUP BY type, code
            ), entries AS (
                SELECT g.type,
                       CASE g.type WHEN 'client' THEN 1 WHEN 'tech' THEN 2 ELSE 3 END AS type_order,
                       g.code,
                       CASE g.type WHEN 'client' THEN c.display_name WHEN 'tech' THEN t.name ELSE r.name END AS name,
                       COALESCE(CASE g.type WHEN 'client' THEN d.name WHEN 'tech' THEN t.category
                                            ELSE r.role_group END, '') AS category,
                       g.aliases, g.alias_keys
                  FROM grouped g
                  LEFT JOIN master.client c ON g.type = 'client' AND c.client_id = g.code
                  LEFT JOIN master.domain d ON d.domain_id = c.domain_id
                  LEFT JOIN master.tech t ON g.type = 'tech' AND t.tech_id = g.code
                  LEFT JOIN master.role r ON g.type = 'role' AND r.role_id = g.code
            ), matched AS (
                SELECT * FROM entries
                 WHERE CAST(:query AS text) IS NULL
                    OR EXISTS (SELECT 1 FROM unnest(aliases || alias_keys || ARRAY[code, name]::text[]) AS field(value)
                                WHERE strpos(lower(field.value), lower(CAST(:query AS text))) > 0)
            )
            """;

    private static final String PAGE = """
            SELECT type, code, name, category, aliases FROM matched
             WHERE CAST(:type AS text) IS NULL OR type = :type
             ORDER BY type_order, code
             OFFSET :offset LIMIT :limit
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public DictionaryQueryRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<DictionaryEntryResponse> find(DictionaryType type, String query, long offset, int limit) {
        return jdbc.query(ENTRIES + PAGE, params(type, query).addValue("offset", offset).addValue("limit", limit),
                (rs, i) -> new DictionaryEntryResponse(
                        DictionaryType.from(rs.getString("type")).orElseThrow(),
                        rs.getString("code"),
                        // FK가 있어서 마스터가 없을 일은 없지만, 비면 코드로 보여 줌
                        rs.getString("name") == null ? rs.getString("code") : rs.getString("name"),
                        rs.getString("category"),
                        toList(rs.getArray("aliases"))));
    }

    /** 검색어에 맞는 종류별 개수. 0개인 종류도 0으로 채움 */
    public Map<String, Long> countByType(String query) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (DictionaryType type : DictionaryType.values()) {
            counts.put(type.value(), 0L);
        }
        jdbc.query(ENTRIES + "SELECT type, COUNT(*) AS n FROM matched GROUP BY type", params(null, query),
                rs -> {
                    counts.put(rs.getString("type"), rs.getLong("n"));
                });
        return counts;
    }

    /**
     * 조회 키(alias_key)가 이 중 하나인 활성 별칭이 가리키는 코드 중 가장 앞의 것 (#150). 규칙마다 최신 revision이 active인 것만.
     * entityType은 rule_version.entity_type 값 그대로 (화면 사전에 없는 project도 받음)
     */
    public Optional<String> findActiveAliasCode(String entityType, Collection<String> aliasKeys) {
        if (aliasKeys.isEmpty()) {
            return Optional.empty();
        }
        // 사전 쓰기(DictionaryEditRepository, jeve-jev register_alias)가 잡는 dict:catalog를 공유로 잡아서
        // 여기서 읽은 뒤 커밋할 때까지 별칭이 안 바뀌게 함. 마스터 추가끼리는 막지 않음.
        // 별칭 추가가 마스터 이름을 보는 쪽은 #152
        jdbc.queryForObject("SELECT pg_advisory_xact_lock_shared(hashtext('dict:catalog'))", Map.of(), Object.class);
        return jdbc.queryForList("""
                        SELECT code FROM (
                            SELECT CASE v.entity_type WHEN 'client' THEN v.client_id WHEN 'project' THEN v.project_id
                                                      WHEN 'tech' THEN v.tech_id WHEN 'role' THEN v.role_id END AS code
                              FROM dictionary.rule_version v
                             WHERE v.entity_type = :type
                               AND v.alias_key IN (:keys)
                               AND v.status = 'active'
                               AND NOT EXISTS (SELECT 1 FROM dictionary.rule_version newer
                                                WHERE newer.rule_id = v.rule_id AND newer.revision > v.revision)
                        ) owners
                         WHERE code IS NOT NULL
                         ORDER BY code
                         LIMIT 1
                        """,
                new MapSqlParameterSource().addValue("type", entityType).addValue("keys", aliasKeys),
                String.class).stream().findFirst();
    }

    /** 사전 버전. catalog 행이 아직 없으면 null */
    public String findVersion() {
        List<String> versions = jdbc.queryForList(
                "SELECT dictionary_version FROM dictionary.catalog WHERE catalog_id = 1", Map.of(), String.class);
        return versions.isEmpty() ? null : versions.getFirst();
    }

    private static List<String> toList(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        try {
            return Arrays.asList((String[]) array.getArray());
        } finally {
            array.free();
        }
    }

    private static MapSqlParameterSource params(DictionaryType type, String query) {
        return new MapSqlParameterSource()
                .addValue("type", type == null ? null : type.value())
                .addValue("query", query);
    }
}
