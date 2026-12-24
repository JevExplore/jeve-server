package com.jevexplore.server.domain.search.repository;

import com.jevexplore.server.global.config.SearchHistoryDataSourceConfig.SearchHistoryDataSourceHolder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 인물 상세 모달에서 표시하는 RDS 프로필과 경력 집계를 조회한다.
 * 짧은 쿼리 제한 시간을 두어 DB 잠금 등이 있어도 상세 모달 전체가 지연되지 않게 한다.
 */
@Repository
public class PersonProfileRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final JsonMapper jsonMapper;
    private final String asOf;

    @Autowired
    public PersonProfileRepository(@Qualifier("searchHistoryDataSourceHolder") SearchHistoryDataSourceHolder pool,
                                   JsonMapper jsonMapper,
                                   @Value("${app.review.person-name-query-timeout-seconds:2}") int timeoutSeconds,
                                   @Value("${app.as-of:}") String asOf) {
        this(pool.dataSource(), jsonMapper, timeoutSeconds, asOf);
    }

    PersonProfileRepository(DataSource dataSource, JsonMapper jsonMapper, int timeoutSeconds, String asOf) {
        if (timeoutSeconds < 1) {
            throw new IllegalArgumentException("person profile query timeout은 1초 이상이어야 합니다");
        }
        JdbcTemplate lookupTemplate = new JdbcTemplate(dataSource);
        lookupTemplate.setQueryTimeout(timeoutSeconds);
        this.jdbcTemplate = new NamedParameterJdbcTemplate(lookupTemplate);
        this.jsonMapper = jsonMapper;
        this.asOf = asOf;
    }

    public Optional<PersonProfileData> findByPersonId(String personId) {
        if (personId == null || personId.isBlank()) {
            return Optional.empty();
        }
        List<PersonProfileData> rows = jdbcTemplate.query("""
                SELECT p.person_id,
                       p.person_name,
                       fp.career_started_on,
                       fp.joined_company_on,
                       COALESCE(fp.has_source_profile, false) AS profile_available,
                       CASE WHEN fp.career_started_on <= settings.as_of THEN
                           EXTRACT(YEAR FROM age(settings.as_of, fp.career_started_on))::integer
                       END AS career_years,
                       fp.certifications::text AS certifications_json,
                       fp.expert_activities,
                       fp.awards,
                       COALESCE(tech_usage.top_used_skills[1 : 5], ARRAY[]::varchar[]) AS top_used_skills,
                       COALESCE(tech_usage.ranked_skills, ARRAY[]::varchar[]) AS ranked_skills,
                       ARRAY(
                           SELECT part.client_id
                             FROM final.participation part
                            WHERE part.person_id = p.person_id
                            GROUP BY part.client_id
                            ORDER BY COUNT(DISTINCT part.project_id)
                                     + COUNT(*) FILTER (WHERE part.project_id IS NULL) DESC,
                                     part.client_id
                       ) AS ranked_client_codes,
                       main_domain.name AS primary_domain_name,
                       main_domain.project_count AS primary_domain_count,
                       CASE WHEN fp.summary_status = 'done' THEN fp.summary END AS summary,
                       CASE WHEN fp.summary_status = 'done' AND btrim(fp.summary) <> '' THEN
                           CASE WHEN fp.summary_model = 'rule' THEN 'rule' ELSE 'ai' END
                       END AS summary_source,
                       CASE WHEN fp.summary_status = 'done' THEN fp.summary_generated_at END AS summary_generated_at
                  FROM identity.person p
                  LEFT JOIN final.person_profile fp ON fp.person_id = p.person_id
                  CROSS JOIN (SELECT COALESCE(CAST(NULLIF(:asOf, '') AS date), work.as_of_date()) AS as_of) settings
                  LEFT JOIN LATERAL (
                      SELECT array_agg(tech.name ORDER BY pt.project_count DESC, tech.name, tech.tech_id)
                                 FILTER (WHERE pt.project_count > 0) AS top_used_skills,
                             array_agg(tech.name ORDER BY pt.project_count DESC, tech.name, tech.tech_id)
                                 AS ranked_skills
                        FROM final.person_tech pt
                        JOIN master.tech tech ON tech.tech_id = pt.tech_id
                       WHERE pt.person_id = p.person_id
                  ) tech_usage ON true
                  LEFT JOIN LATERAL (
                      SELECT domain.name, COUNT(DISTINCT part.project_id)::integer AS project_count
                        FROM final.participation part
                        JOIN master.domain domain ON domain.domain_id = part.domain_id
                       WHERE part.person_id = p.person_id AND NOT part.pre_hire AND part.project_id IS NOT NULL
                       GROUP BY domain.domain_id
                       ORDER BY project_count DESC, MAX(part.period_start) DESC NULLS LAST, domain.domain_id
                       LIMIT 1
                  ) main_domain ON true
                 WHERE p.person_id = :personId
                """,
                Map.of("personId", personId, "asOf", asOf),
                (rs, rowNum) -> {
                    Date startYear = rs.getDate("career_started_on");
                    Date axStartYear = rs.getDate("joined_company_on");
                    OffsetDateTime generatedAt = rs.getObject("summary_generated_at", OffsetDateTime.class);
                    String domainName = rs.getString("primary_domain_name");
                    return new PersonProfileData(
                            rs.getString("person_name"),
                            List.of((String[]) rs.getArray("top_used_skills").getArray()),
                            List.of((String[]) rs.getArray("ranked_skills").getArray()),
                            List.of((String[]) rs.getArray("ranked_client_codes").getArray()),
                            domainName == null ? null : new PrimaryDomain(domainName, rs.getInt("primary_domain_count")),
                            startYear != null ? startYear.toLocalDate().toString() : null,
                            axStartYear != null ? axStartYear.toLocalDate().toString() : null,
                            rs.getObject("career_years", Integer.class),
                            rs.getBoolean("profile_available"),
                            blankToNull(rs.getString("summary")),
                            rs.getString("summary_source"),
                            generatedAt != null ? generatedAt.toInstant().toString() : null,
                            parseCertifications(rs.getString("certifications_json")),
                            splitLines(rs.getString("expert_activities")),
                            splitLines(rs.getString("awards"))
                    );
                });
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public String findCurrentTeam(String personId) {
        // 원천 프로필 테이블은 정규화 서비스가 관리하며 단독 환경에는 없을 수 있다.
        Boolean readable = jdbcTemplate.queryForObject("""
                SELECT EXISTS (
                    SELECT FROM pg_class relation
                    JOIN pg_namespace schema ON schema.oid = relation.relnamespace
                    WHERE schema.nspname = 'jev_api' AND relation.relname = 'profiles'
                      AND has_schema_privilege(schema.oid, 'USAGE')
                      AND has_table_privilege(relation.oid, 'SELECT')
                )
                """, Map.of(), Boolean.class);
        if (!Boolean.TRUE.equals(readable)) {
            return null;
        }

        return jdbcTemplate.query("""
                SELECT btrim(item->>'team_name')
                  FROM jev_api.profiles profile
                  CROSS JOIN LATERAL (SELECT CAST(profile.context AS jsonb)->'career_history' AS history) source
                  CROSS JOIN LATERAL jsonb_array_elements(
                      CASE WHEN jsonb_typeof(source.history) = 'array' THEN source.history ELSE '[]'::jsonb END
                  ) AS history(item)
                 WHERE profile.person_id = :personId
                   AND btrim(item->>'end_date') = '현재'
                   AND jsonb_typeof(item->'team_name') = 'string'
                   AND btrim(item->>'team_name') <> ''
                 ORDER BY item->>'start_date' DESC NULLS LAST, item->>'team_name'
                 LIMIT 1
                """, Map.of("personId", personId), rs -> rs.next() ? rs.getString(1) : null);
    }

    List<Map<String, String>> parseCertifications(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = jsonMapper.readTree(json);
            if (!root.isArray()) {
                return List.of();
            }
            List<Map<String, String>> result = new ArrayList<>();
            for (JsonNode item : root) {
                if (item.isString()) {
                    String name = item.asString().trim();
                    if (!name.isEmpty()) {
                        Map<String, String> entry = new LinkedHashMap<>();
                        entry.put("name", name);
                        entry.put("issuer", null);
                        entry.put("acquiredDate", null);
                        result.add(entry);
                    }
                } else if (item.isObject()) {
                    String name = firstText(item, "cert_name", "name");
                    if (name == null) {
                        continue;
                    }
                    Map<String, String> entry = new LinkedHashMap<>();
                    entry.put("name", name);
                    entry.put("issuer", firstText(item, "issuer"));
                    entry.put("acquiredDate", firstText(item, "acquired_date", "acquiredDate"));
                    result.add(entry);
                }
            }
            result.sort(Comparator.comparing(
                    entry -> acquiredDate(entry.get("acquiredDate")),
                    Comparator.nullsLast(Comparator.reverseOrder())));
            return result;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private static LocalDate acquiredDate(String date) {
        if (date == null) {
            return null;
        }
        try {
            return LocalDate.parse(date,
                    date.length() == 8 ? DateTimeFormatter.BASIC_ISO_DATE : DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    static List<String> splitLines(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        for (String raw : text.split("\\r?\\n")) {
            String trimmed = raw.strip();
            // 원천 텍스트의 선행 불릿(-, •, *)은 화면에서 리스트로 그리므로 깔끔히 정리
            if (trimmed.startsWith("- ") || trimmed.startsWith("• ") || trimmed.startsWith("* ")) {
                trimmed = trimmed.substring(2).strip();
            }
            if (!trimmed.isEmpty() && !"-".equals(trimmed)) {
                lines.add(trimmed);
            }
        }
        return lines;
    }

    private static String firstText(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode child = node.get(key);
            if (child != null && !child.isNull()) {
                String value = child.asString("").trim();
                if (!value.isEmpty()) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public record PrimaryDomain(String name, int projectCount) {
    }

    public record PersonProfileData(
            String personName,
            List<String> topUsedSkills,
            List<String> rankedSkills,
            List<String> rankedClientCodes,
            PrimaryDomain primaryDomain,
            String startYear,
            String axStartYear,
            Integer careerYears,
            boolean profileAvailable,
            String summary,
            /** 요약을 만든 방법. ai 또는 rule(LLM 없이 이력을 세서 만듦). 요약이 없으면 null */
            String summarySource,
            String summaryGeneratedAt,
            List<Map<String, String>> certifications,
            List<String> expertActivities,
            List<String> awards
    ) {
    }
}
