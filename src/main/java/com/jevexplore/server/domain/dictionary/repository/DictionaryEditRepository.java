package com.jevexplore.server.domain.dictionary.repository;

import com.jevexplore.server.domain.dictionary.dto.DictionaryType;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 별칭 사전 쓰기 저장소 (#127).
 * 규칙을 물리 삭제하지 않고 dictionary.rule_version에 새 revision을 쌓으며,
 * jeve-jev(app/db.py)와 같은 트랜잭션 자문 잠금(dict:{type}:{aliasKey})과 catalog revision 증가 규칙을 공유함.
 */
@Repository
public class DictionaryEditRepository {

    private static final String LATEST_RULES_BY_KEY = """
            SELECT v.rule_id,
                   v.revision,
                   CASE v.entity_type
                       WHEN 'client' THEN v.client_id
                       WHEN 'tech' THEN v.tech_id
                       WHEN 'role' THEN v.role_id
                   END AS code,
                   v.alias_text,
                   v.status,
                   v.origin
              FROM dictionary.rule_version v
             WHERE v.entity_type = :type
               AND v.alias_key = :aliasKey
               AND NOT EXISTS (
                   SELECT 1 FROM dictionary.rule_version newer
                    WHERE newer.rule_id = v.rule_id AND newer.revision > v.revision
               )
             ORDER BY v.created_at DESC, v.revision DESC
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public DictionaryEditRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** jeve-jev app/db.py register_alias와 동일한 순서: dict:catalog -> dict:{type}:{aliasKey} (교착 방지) */
    public void lockAliasKey(DictionaryType type, String aliasKey) {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(hashtext('dict:catalog'))", Map.of(), Object.class);
        jdbc.queryForObject(
                "SELECT pg_advisory_xact_lock(hashtext(:lockKey))",
                Map.of("lockKey", "dict:" + type.value() + ":" + aliasKey),
                Object.class
        );
    }

    public boolean masterExists(DictionaryType type, String code) {
        String sql = switch (type) {
            case CLIENT -> "SELECT EXISTS (SELECT 1 FROM master.client WHERE client_id = :code)";
            case TECH -> "SELECT EXISTS (SELECT 1 FROM master.tech WHERE tech_id = :code)";
            case ROLE -> "SELECT EXISTS (SELECT 1 FROM master.role WHERE role_id = :code)";
        };
        Boolean exists = jdbc.queryForObject(sql, Map.of("code", code), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }

    /** 별칭 사전과 마스터 추가가 사용하는 이름 칸. 대상 코드의 이름은 자기 별칭으로 등록할 수 있음. */
    public List<String> findOtherMasterNames(DictionaryType type, String code) {
        String sql = switch (type) {
            case CLIENT -> """
                    SELECT unnest(ARRAY[name, display_name, abbr]) AS name FROM master.client WHERE client_id <> :code
                    """;
            case TECH -> "SELECT name FROM master.tech WHERE tech_id <> :code";
            case ROLE -> """
                    SELECT unnest(ARRAY[name, full_name, ko_name]) AS name FROM master.role WHERE role_id <> :code
                    """;
        };
        return jdbc.queryForList(sql, Map.of("code", code), String.class);
    }

    public List<LatestRule> findLatestRules(DictionaryType type, String aliasKey) {
        return jdbc.query(
                LATEST_RULES_BY_KEY,
                Map.of("type", type.value(), "aliasKey", aliasKey),
                (rs, rowNum) -> new LatestRule(
                        rs.getObject("rule_id", UUID.class),
                        rs.getLong("revision"),
                        rs.getString("code"),
                        rs.getString("alias_text"),
                        rs.getString("status"),
                        rs.getString("origin")
                )
        );
    }

    public UUID createRule() {
        return jdbc.queryForObject(
                "INSERT INTO dictionary.rule DEFAULT VALUES RETURNING rule_id",
                Map.of(),
                UUID.class
        );
    }

    public void insertRuleVersion(
            UUID ruleId,
            long revision,
            DictionaryType type,
            String aliasKey,
            String aliasText,
            String code,
            String status,
            String conditionsJson
    ) {
        String targetColumn = switch (type) {
            case CLIENT -> "client_id";
            case TECH -> "tech_id";
            case ROLE -> "role_id";
        };
        String sql = """
                INSERT INTO dictionary.rule_version
                  (rule_id, revision, entity_type, alias_key, alias_text, %s, origin, status, conditions)
                VALUES
                  (:ruleId, :revision, :type, :aliasKey, :aliasText, :code, 'user2', :status, CAST(:conditions AS jsonb))
                """.formatted(targetColumn);
        jdbc.update(sql, new MapSqlParameterSource()
                .addValue("ruleId", ruleId)
                .addValue("revision", revision)
                .addValue("type", type.value())
                .addValue("aliasKey", aliasKey)
                .addValue("aliasText", aliasText)
                .addValue("code", code)
                .addValue("status", status)
                .addValue("conditions", conditionsJson));
    }

    public CatalogState bumpCatalog() {
        return jdbc.queryForObject(
                """
                INSERT INTO dictionary.catalog (catalog_id, revision)
                VALUES (1, 1)
                ON CONFLICT (catalog_id) DO UPDATE
                SET revision = dictionary.catalog.revision + 1, updated_at = now()
                RETURNING revision, dictionary_version
                """,
                Map.of(),
                (rs, rowNum) -> new CatalogState(rs.getLong("revision"), rs.getString("dictionary_version"))
        );
    }

    public UUID insertRefreshJob(UUID ruleId) {
        return jdbc.queryForObject(
                """
                INSERT INTO ops.refresh_job (trigger_type, rule_id, status)
                VALUES ('RULE_CHANGE', :ruleId, 'pending')
                RETURNING job_id
                """,
                Map.of("ruleId", ruleId),
                UUID.class
        );
    }

    public record LatestRule(UUID ruleId, long revision, String code, String aliasText, String status, String origin) {
    }

    public record CatalogState(long revision, String dictionaryVersion) {
    }
}
