package com.jevexplore.server.domain.search.repository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * search.query_history (질문 기록). JPA 엔티티 없이 JDBC로.
 * 다른 사람 기록은 user_id 조건으로 안 보이고, 지운 기록(is_hidden)도 안 보임
 */
@Repository
public class QuestionHistoryRepository {

    /** 검색 에이전트가 Cypher를 안 돌려주는 동안 cypher(NOT NULL) 자리 */
    private static final String NO_CYPHER = "";

    private static final RowMapper<QuestionHistoryRow> ROW = (rs, i) -> new QuestionHistoryRow(
            rs.getObject("history_id", UUID.class),
            rs.getString("question_text"),
            rs.getString("title"),
            rs.getBoolean("is_pinned"),
            (Integer) rs.getObject("result_count"),
            rs.getInt("last_step"),
            toInstant(rs.getTimestamp("created_at")),
            toInstant(rs.getTimestamp("updated_at")));

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper jsonMapper;

    /**
     * 기록 전용 템플릿에 짧은 쿼리 제한 시간. 검색 뒤 기록 저장이 잠금으로 길어지면 예외 → SearchService가
     * historyId 없이 결과만 줌 (ingress 타임아웃까지 붙잡고 있지 않게)
     */
    public QuestionHistoryRepository(DataSource dataSource, JsonMapper jsonMapper,
                                     @Value("${app.search.history-query-timeout-seconds}") int timeoutSeconds) {
        // 0이면 JDBC 제한이 풀리고 음수는 의미가 없어서 시작할 때 막음
        if (timeoutSeconds < 1) {
            throw new IllegalArgumentException("app.search.history-query-timeout-seconds는 1 이상이어야 합니다");
        }
        JdbcTemplate template = new JdbcTemplate(dataSource);
        template.setQueryTimeout(timeoutSeconds);
        this.jdbc = new NamedParameterJdbcTemplate(template);
        this.jsonMapper = jsonMapper;
    }

    /** 결과 쿼리 없이 (ask로 시작한 기록, 테스트) */
    public UUID create(UUID userId, String question, Integer resultCount) {
        return create(userId, question, resultCount, null);
    }

    /** query: ready면 그 결과를 만든 쿼리, ask면 null('') */
    public UUID create(UUID userId, String question, Integer resultCount, ResultQuery query) {
        return jdbc.queryForObject("""
                INSERT INTO search.query_history (user_id, question_text, cypher, cypher_params, result_count)
                VALUES (:userId, :question, :cypher, CAST(:cypherParams AS jsonb), CAST(:resultCount AS int))
                RETURNING history_id
                """, withQuery(new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("question", question)
                .addValue("resultCount", resultCount), query), UUID.class);
    }

    /**
     * 같은 검색에서 이어 물은 질문을 붙이고 단계를 하나 올림. 결과 인원과 다시 열 쿼리를 같은 UPDATE에서 바꿈
     * (따로 쓰면 하나만 실패했을 때 목록 인원과 다시 연 결과가 어긋남).
     * - ready: 결과 인원(모르면 null), 쿼리(안 오면 '')
     * - ask: 결과 인원은 그대로, 쿼리는 ''로. 남기면 다시 열 때 앞 결과 쿼리에 답 안 한 질문이 섞여서 맥락이 틀어짐
     * 마지막 단계가 expectedStep일 때만 (다른 탭이 먼저 이어 물었으면 안 붙임). 반영되면 새 last_step,
     * 내 기록이 아니거나 지운 기록이거나 단계가 안 맞으면 empty
     */
    public Optional<Integer> appendFollowup(UUID historyId, UUID userId, int expectedStep, String question,
                                            boolean ready, Integer resultCount, ResultQuery query) {
        return jdbc.query("""
                UPDATE search.query_history
                   SET followups = followups || jsonb_build_array(CAST(:question AS text)),
                       last_step = last_step + 1,
                       result_count = CASE WHEN CAST(:ready AS boolean) THEN CAST(:resultCount AS int) ELSE result_count END,
                       cypher = :cypher,
                       cypher_params = CAST(:cypherParams AS jsonb),
                       updated_at = now()
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false
                   AND last_step = :expectedStep
                RETURNING last_step
                """, withQuery(params(historyId, userId)
                .addValue("expectedStep", expectedStep)
                .addValue("question", question)
                .addValue("ready", ready)
                .addValue("resultCount", resultCount), ready ? query : null),
                (rs, i) -> rs.getInt("last_step")).stream().findFirst();
    }

    /** 되묻기에 답해서 결과가 나왔을 때. 결과 인원과 다시 열 쿼리를 한 번에. 마지막 단계가 step일 때만 */
    public int updateResult(UUID historyId, UUID userId, int step, Integer resultCount, ResultQuery query) {
        return jdbc.update("""
                UPDATE search.query_history
                   SET result_count = CAST(:resultCount AS int),
                       cypher = :cypher,
                       cypher_params = CAST(:cypherParams AS jsonb),
                       updated_at = now()
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false AND last_step = :step
                """, withQuery(params(historyId, userId).addValue("step", step).addValue("resultCount", resultCount), query));
    }

    /** 지우지 않은 내 기록이고 마지막 단계가 step인지 (되묻기가 또 되물었을 때) */
    public boolean isCurrent(UUID historyId, UUID userId, int step) {
        return !jdbc.queryForList("""
                SELECT 1 FROM search.query_history
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false AND last_step = :step
                """, params(historyId, userId).addValue("step", step), Integer.class).isEmpty();
    }

    /** 쿼리가 없으면 ''와 {} (다시 열기 불가) */
    private MapSqlParameterSource withQuery(MapSqlParameterSource source, ResultQuery query) {
        String cypher = query == null || query.cypher() == null ? NO_CYPHER : query.cypher();
        Map<String, Object> params = query == null || query.cypherParams() == null || cypher.isEmpty()
                ? Map.of() : query.cypherParams();
        return source.addValue("cypher", cypher).addValue("cypherParams", jsonMapper.writeValueAsString(params));
    }

    /** 결과 다시 열기용. 처음 질문 + 이어 물은 질문 순서대로, 저장된 쿼리. 내 기록이 아니거나 지운 기록이면 empty */
    public Optional<StoredQuery> findStoredQuery(UUID historyId, UUID userId) {
        return jdbc.query("""
                SELECT question_text, followups::text AS followups, cypher, cypher_params::text AS cypher_params, last_step
                  FROM search.query_history
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false
                """, params(historyId, userId), (rs, i) -> {
                    List<String> questions = new ArrayList<>();
                    questions.add(rs.getString("question_text"));
                    questions.addAll(jsonMapper.readValue(rs.getString("followups"), new TypeReference<List<String>>() {
                    }));
                    Map<String, Object> cypherParams = jsonMapper.readValue(rs.getString("cypher_params"),
                            new TypeReference<Map<String, Object>>() {
                            });
                    return new StoredQuery(questions, rs.getString("cypher"), cypherParams, rs.getInt("last_step"));
                }).stream().findFirst();
    }

    /** 최근 순. 고정은 화면에서 따로 묶음 */
    public List<QuestionHistoryRow> findVisible(UUID userId, int limit) {
        return jdbc.query("""
                SELECT history_id, question_text, title, is_pinned, result_count, last_step, created_at, updated_at
                  FROM search.query_history
                 WHERE user_id = :userId AND is_hidden = false
                 ORDER BY updated_at DESC, history_id
                 LIMIT :limit
                """, new MapSqlParameterSource().addValue("userId", userId).addValue("limit", limit), ROW);
    }

    public Optional<QuestionHistoryRow> findVisible(UUID historyId, UUID userId) {
        return jdbc.query("""
                SELECT history_id, question_text, title, is_pinned, result_count, last_step, created_at, updated_at
                  FROM search.query_history
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false
                """, params(historyId, userId), ROW).stream().findFirst();
    }

    /**
     * 이름·고정만 바꿈. null인 칸은 그대로. 이름을 바꿔도 최근 순서(updated_at)는 안 바뀜.
     * clearTitle이면 이름을 지워서 처음 질문으로 돌아감
     */
    /** 이 요청이 바꾼 행을 바로 돌려줌 (따로 다시 읽으면 그사이 다른 PATCH·DELETE가 섞임). 없으면 empty */
    public Optional<QuestionHistoryRow> updateDisplay(UUID historyId, UUID userId, String title, boolean clearTitle,
                                                      Boolean pinned) {
        return jdbc.query("""
                UPDATE search.query_history
                   SET title = CASE WHEN CAST(:clearTitle AS boolean) THEN NULL ELSE COALESCE(CAST(:title AS varchar), title) END,
                       is_pinned = COALESCE(CAST(:pinned AS boolean), is_pinned)
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false
                RETURNING history_id, question_text, title, is_pinned, result_count, last_step, created_at, updated_at
                """, params(historyId, userId)
                .addValue("title", title)
                .addValue("clearTitle", clearTitle)
                .addValue("pinned", pinned), ROW).stream().findFirst();
    }

    /** 지우기 = 숨김 (ERD is_hidden). 다시 보이게 하는 API는 없음 */
    public int hide(UUID historyId, UUID userId) {
        return jdbc.update("""
                UPDATE search.query_history
                   SET is_hidden = true, updated_at = now()
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false
                """, params(historyId, userId));
    }

    private static MapSqlParameterSource params(UUID historyId, UUID userId) {
        return new MapSqlParameterSource().addValue("historyId", historyId).addValue("userId", userId);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    public record QuestionHistoryRow(UUID historyId, String question, String title, boolean pinned,
                                     Integer resultCount, int lastStep, Instant createdAt, Instant updatedAt) {
    }

    /** questions: 처음 질문부터 이어 물은 순서. cypher가 ''이면 다시 열 수 없음. lastStep: 다시 연 세션이 붙을 단계 */
    public record StoredQuery(List<String> questions, String cypher, Map<String, Object> cypherParams, int lastStep) {

        public boolean replayable() {
            return cypher != null && !cypher.isBlank();
        }
    }

    /** ready 결과를 만든 쿼리 (에이전트 명세 2절 [요청]). 둘 다 null일 수 있음 */
    public record ResultQuery(String cypher, Map<String, Object> cypherParams) {
    }
}
