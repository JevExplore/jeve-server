package com.jevexplore.server.global.db;

import com.jevexplore.server.domain.search.repository.PersonProfileRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"app.search.history-pool.enabled=false", "app.as-of=2026-01-01"})
@Transactional
class LatestErdMigrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PersonProfileRepository personProfileRepository;

    @Test
    void migratesAll30TablesAnd2ViewsWithoutCompatView() {
        Integer tableCount = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM information_schema.tables
                WHERE table_schema IN ('auth','search','master','dictionary','source','identity','work','final','ops')
                  AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'
                """, Integer.class);
        Integer viewCount = jdbcTemplate.queryForObject("""
                SELECT count(*)
                FROM information_schema.tables
                WHERE table_schema = 'final'
                  AND table_type = 'VIEW'
                """, Integer.class);
        // V2 호환 뷰는 V3에서 지움
        String oldAppUser = jdbcTemplate.queryForObject(
                "SELECT to_regclass('identity.app_user')::text", String.class);
        String newAppUser = jdbcTemplate.queryForObject(
                "SELECT to_regclass('auth.app_user')::text", String.class);
        String queryHistory = jdbcTemplate.queryForObject(
                "SELECT to_regclass('search.query_history')::text", String.class);

        String personProfile = jdbcTemplate.queryForObject(
                "SELECT to_regclass('final.person_profile')::text", String.class);

        assertThat(tableCount).isEqualTo(30);
        assertThat(viewCount).isEqualTo(2);
        assertThat(oldAppUser).isNull();
        assertThat(newAppUser).isNotNull();
        assertThat(queryHistory).isNotNull();
        assertThat(personProfile).isNotNull();
    }

    @Test
    void exposesOnlyCompletedSummaryAlongsideProfileFields() {
        seedCareerRow("T9011", "T9011-001");
        var identityOnly = personProfileRepository.findByPersonId("T9011").orElseThrow();
        assertThat(identityOnly.startYear()).isNull();
        assertThat(identityOnly.axStartYear()).isNull();
        assertThat(identityOnly.careerYears()).isNull();
        assertThat(identityOnly.profileAvailable()).isFalse();

        jdbcTemplate.update("INSERT INTO final.person_profile (person_id) VALUES ('T9011')");
        assertThat(personProfileRepository.findByPersonId("T9011").orElseThrow().profileAvailable()).isFalse();

        jdbcTemplate.update("""
                UPDATE final.person_profile
                   SET career_started_on = DATE '2020-01-02', has_source_profile = true,
                       awards = '포상', summary = '요약', summary_generated_at = now()
                 WHERE person_id = 'T9011'
                """);

        var pending = personProfileRepository.findByPersonId("T9011").orElseThrow();
        assertThat(pending.summary()).isNull();
        assertThat(pending.summarySource()).isNull();
        assertThat(pending.summaryGeneratedAt()).isNull();
        assertThat(pending.awards()).containsExactly("포상");
        assertThat(pending.startYear()).isEqualTo("2020-01-02");
        assertThat(pending.axStartYear()).isNull();
        assertThat(pending.careerYears()).isEqualTo(5);
        assertThat(pending.profileAvailable()).isTrue();

        jdbcTemplate.update("UPDATE final.person_profile SET summary_status = 'done' WHERE person_id = 'T9011'");

        var done = personProfileRepository.findByPersonId("T9011").orElseThrow();
        assertThat(done.summary()).isEqualTo("요약");
        assertThat(done.summarySource()).isEqualTo("ai");
        assertThat(done.summaryGeneratedAt()).isNotNull();

        jdbcTemplate.update("UPDATE final.person_profile SET summary_model = 'rule' WHERE person_id = 'T9011'");
        assertThat(personProfileRepository.findByPersonId("T9011").orElseThrow().summarySource()).isEqualTo("rule");

        // 근거가 없어 요약을 못 만든 사람
        jdbcTemplate.update("UPDATE final.person_profile SET summary = NULL WHERE person_id = 'T9011'");
        assertThat(personProfileRepository.findByPersonId("T9011").orElseThrow().summarySource()).isNull();
    }

    @Test
    void rejectsOutboxUnknownStatus() {
        // V3: dev에만 있던 outbox status CHECK를 빈 DB에도 추가. 사람 FK에 막힌 게 아니라 CHECK(23514)에 막혔는지까지 봄
        seedCareerRow("T9010", "T9010-001");
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO ops.outbox (aggregate, aggregate_id, event_type, payload, payload_hash, person_id,
                                        publish_revision, status)
                VALUES ('participation', 'p-1', 'UPSERT', '{}'::jsonb, 'hash', 'T9010', 1, 'done')
                """))
                .rootCause()
                .isInstanceOfSatisfying(java.sql.SQLException.class,
                        ex -> assertThat(ex.getSQLState()).isEqualTo("23514"));
    }

    @Test
    void rejectsSameSourceDocumentTwice() {
        // V3: (bucket, object_key, content_hash) UNIQUE. S3 같은 파일을 두 번 적재하지 않게
        String insert = """
                INSERT INTO source.document (source_id, bucket, object_key, content_hash)
                VALUES (?, 'test-bucket', 'test/dup.json', 'same-hash')
                """;
        jdbcTemplate.update(insert, UUID.randomUUID());
        assertThatThrownBy(() -> jdbcTemplate.update(insert, UUID.randomUUID()))
                .rootCause()
                .isInstanceOfSatisfying(java.sql.SQLException.class,
                        ex -> assertThat(ex.getSQLState()).isEqualTo("23505"));
    }

    @Test
    void rejectsReviewTaskHeldWithoutHoldAction() {
        seedCareerRow("T9001", "T9001-001");

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO work.review_task (
                    row_id, source_revision, branch, status, reason_codes, opened_career_revision, answer_action
                ) VALUES ('T9001-001', 1, 'tech', 'held', ARRAY['UNSURE'], 1, 'approve')
                """))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsInvalidNormItemReasonCode() {
        seedCareerRow("T9002", "T9002-001");

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO work.norm_item (
                    row_id, source_revision, branch, field_name, display_order, raw_value, status, reason_code
                ) VALUES ('T9002-001', 1, 'tech', 'tech', 1, 'Java', 'pending', 'LOW_CONFIDENCE')
                """))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsRuleVersionBlockedWithoutReason() {
        UUID ruleId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO dictionary.rule (rule_id) VALUES (?)", ruleId);

        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO dictionary.rule_version (
                    rule_id, revision, entity_type, alias_key, origin, status
                ) VALUES (?, 1, 'role', '팀장', 'baseline', 'blocked')
                """, ruleId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void rejectsMasterChangeLogAppliedWithoutEntityKey() {
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO master.change_log (entity, change, status, changed_at)
                VALUES ('project', 'new', 'applied', now())
                """))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private void seedCareerRow(String personId, String rowId) {
        UUID sourceId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO identity.person (person_id, person_name, start_year, ax_start_year)
                VALUES (?, '테스트', DATE '2020-01-01', DATE '2021-01-01')
                """, personId);
        jdbcTemplate.update("""
                INSERT INTO source.document (source_id, bucket, object_key, content_hash)
                VALUES (?, 'test-bucket', ?, 'hash')
                """, sourceId, "test/" + personId + ".json");
        jdbcTemplate.update("""
                INSERT INTO source."row" (row_id, source_revision, source_id, person_id, raw_json, raw_hash)
                VALUES (?, 1, ?, ?, '{}'::jsonb, 'rowhash')
                """, rowId, sourceId, personId);
        jdbcTemplate.update("""
                INSERT INTO work.career (row_id, source_revision, period_start, period_end, period_end_type, load_phase, review_status)
                VALUES (?, 1, DATE '2022-01-01', DATE '2022-12-31', 'recorded', 'baseline', 'pending')
                """, rowId);
    }
}
