package com.jevexplore.server.domain.search.repository;

import com.jevexplore.server.global.config.SearchHistoryDataSourceConfig;
import com.jevexplore.server.global.config.SearchHistoryDataSourceConfig.SearchHistoryDataSourceHolder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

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
     * 기록 전용 풀·템플릿에 짧은 커넥션 대기 및 쿼리 제한 시간(#92). 검색 뒤 기록 저장이 풀 포화나 잠금으로 길어지면
     * 예외 → SearchService가 historyId 없이 결과만 줌 (ingress 타임아웃까지 붙잡고 있지 않게)
     */
    public QuestionHistoryRepository(
            @Qualifier(SearchHistoryDataSourceConfig.HOLDER) SearchHistoryDataSourceHolder dataSourceHolder,
            JsonMapper jsonMapper,
            @Value("${app.search.history-query-timeout-seconds}") int timeoutSeconds) {
        // 0이면 JDBC 제한이 풀리고 음수는 의미가 없어서 시작할 때 막음
        if (timeoutSeconds < 1) {
            throw new IllegalArgumentException("app.search.history-query-timeout-seconds는 1 이상이어야 합니다");
        }
        JdbcTemplate template = new JdbcTemplate(dataSourceHolder.dataSource());
        template.setQueryTimeout(timeoutSeconds);
        this.jdbc = new NamedParameterJdbcTemplate(template);
        this.jsonMapper = jsonMapper;
    }

    /** 결과 쿼리 없이 (테스트) */
    public UUID create(UUID userId, String question, Integer resultCount) {
        return create(userId, question, resultCount, null);
    }

    /** query: ready 결과를 만든 쿼리 (안 오면 null → '') */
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
     * parentStep에서 이어 물은 질문을 붙이고 단계를 하나 올림. 결과 인원과 다시 열 쿼리를 같은 UPDATE에서 바꿈
     * (따로 쓰면 하나만 실패했을 때 목록 인원과 다시 연 결과가 어긋남).
     * parentStep이 마지막 단계가 아니면(지난 질문에서 다시 물음, 다른 탭이 먼저 이어 물음) step_parents에 앞 단계 번호를 남겨 갈래로 저장(#184).
     * 그 단계에서 같은 질문을 이미 물었으면 새 단계를 안 만들고 그 단계의 결과만 바꿈 (답을 못 받아 다시 보냄, 같은 버튼을 또 누름).
     * 저장된 단계 번호, 내 기록이 아니거나 지운 기록이거나 없는 단계면 empty
     */
    public Optional<Integer> appendFollowup(UUID historyId, UUID userId, int parentStep, String question,
                                            Integer resultCount, ResultQuery query) {
        MapSqlParameterSource source = withQuery(params(historyId, userId)
                .addValue("parentStep", parentStep)
                .addValue("question", question)
                .addValue("resultCount", resultCount), query);
        // 같은 질문 둘이 동시에 와도 하나만 붙음. 늦은 쪽은 잠금이 풀린 뒤 NOT EXISTS를 다시 보고 0건이 되어 아래로 감
        return append(source).or(() -> replaceSame(source));
    }

    private Optional<Integer> append(MapSqlParameterSource source) {
        return jdbc.query("""
                UPDATE search.query_history
                   SET followups = followups || jsonb_build_array(CAST(:question AS text)),
                       last_step = last_step + 1,
                       step_parents = CASE WHEN last_step = :parentStep THEN step_parents
                                           ELSE step_parents || jsonb_build_object((last_step + 1)::text, CAST(:parentStep AS int)) END,
                       result_count = CAST(:resultCount AS int),
                       cypher = :cypher,
                       cypher_params = CAST(:cypherParams AS jsonb),
                       updated_at = now()
                 WHERE history_id = :historyId AND user_id = :userId AND is_hidden = false
                   AND :parentStep BETWEEN 1 AND last_step
                   AND NOT EXISTS (
                       SELECT 1 FROM jsonb_array_elements_text(followups) WITH ORDINALITY AS asked(question, parent)
                        WHERE asked.question = :question
                          AND COALESCE((step_parents ->> (asked.parent + 1)::text)::int, asked.parent) = :parentStep)
                RETURNING last_step
                """, source, (rs, i) -> rs.getInt("last_step")).stream().findFirst();
    }

    /**
     * parentStep에서 같은 질문으로 저장한 단계의 결과를 새 결과로 바꿈. 마지막 단계는 본 컬럼에, 그 앞 단계는 archived_steps에 있음.
     * updated_at은 마지막 단계를 물은 시각이라 앞 단계를 바꿀 때는 그대로 둠
     */
    private Optional<Integer> replaceSame(MapSqlParameterSource source) {
        return jdbc.query("""
                UPDATE search.query_history AS history
                   SET result_count = CASE WHEN last_step = same.step THEN CAST(:resultCount AS int) ELSE result_count END,
                       cypher = CASE WHEN last_step = same.step THEN :cypher ELSE cypher END,
                       cypher_params = CASE WHEN last_step = same.step THEN CAST(:cypherParams AS jsonb) ELSE cypher_params END,
                       updated_at = CASE WHEN last_step = same.step THEN now() ELSE updated_at END,
                       archived_steps = CASE WHEN last_step = same.step THEN archived_steps
                                             ELSE archived_steps || jsonb_build_object(same.step::text, jsonb_build_object(
                                                 'cypher', CAST(:cypher AS text),
                                                 'cypherParams', CAST(:cypherParams AS jsonb),
                                                 'resultCount', CAST(:resultCount AS int),
                                                 'askedAt', now())) END
                  FROM (SELECT saved.history_id, max(asked.parent + 1)::int AS step
                          FROM search.query_history AS saved,
                               jsonb_array_elements_text(saved.followups) WITH ORDINALITY AS asked(question, parent)
                         WHERE saved.history_id = :historyId AND saved.user_id = :userId
                           AND asked.question = :question
                           AND COALESCE((saved.step_parents ->> (asked.parent + 1)::text)::int, asked.parent) = :parentStep
                         GROUP BY saved.history_id) AS same
                 WHERE history.history_id = same.history_id AND history.is_hidden = false
                RETURNING same.step
                """, source, (rs, i) -> rs.getInt("step")).stream().findFirst();
    }

    /** 쿼리가 없으면 ''와 {} (다시 열기 불가) */
    private MapSqlParameterSource withQuery(MapSqlParameterSource source, ResultQuery query) {
        String cypher = query == null || query.cypher() == null ? NO_CYPHER : query.cypher();
        Map<String, Object> params = query == null || query.cypherParams() == null || cypher.isEmpty()
                ? Map.of() : query.cypherParams();
        return source.addValue("cypher", cypher).addValue("cypherParams", jsonMapper.writeValueAsString(params));
    }

    /** 결과 다시 열기용. 단계 번호 순서의 질문, 단계마다 저장된 쿼리와 앞 단계 번호. 내 기록이 아니거나 지운 기록이면 empty */
    public Optional<StoredQuery> findStoredQuery(UUID historyId, UUID userId) {
        return jdbc.query("""
                SELECT question_text, followups::text AS followups, cypher, cypher_params::text AS cypher_params, last_step, result_count,
                       created_at, updated_at, archived_steps::text AS archived_steps, step_parents::text AS step_parents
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
                    Map<Integer, SavedStep> archived = jsonMapper.readValue(rs.getString("archived_steps"),
                            new TypeReference<Map<Integer, SavedStep>>() {});
                    Map<Integer, Integer> parents = jsonMapper.readValue(rs.getString("step_parents"),
                            new TypeReference<Map<Integer, Integer>>() {});
                    int lastStep = rs.getInt("last_step");
                    SavedStep latest = new SavedStep(rs.getString("cypher"), cypherParams,
                            (Integer) rs.getObject("result_count"), toInstant(rs.getTimestamp("updated_at")));
                    return new StoredQuery(questions, lastStep, latest, archived, parents, toInstant(rs.getTimestamp("created_at")));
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

    /** questions는 물은 순서 (n번째가 n단계). parents는 바로 앞 단계가 아닌 단계에서 갈라진 것만 {단계: 앞 단계} */
    public record StoredQuery(List<String> questions, int lastStep, SavedStep latest, Map<Integer, SavedStep> archived,
                              Map<Integer, Integer> parents, Instant createdAt) {
        public SavedStep step(int number) {
            return number == lastStep ? latest : archived.get(number);
        }

        /** 이 단계가 이어 물은 앞 단계. 처음 질문이면 null. 앞 단계일 수 없는 값이면 바로 앞 단계로 봄 (끝없이 돌지 않게) */
        public Integer parentOf(int number) {
            if (number <= 1) {
                return null;
            }
            Integer parent = parents.get(number);
            return parent == null || parent < 1 || parent >= number ? Integer.valueOf(number - 1) : parent;
        }

        /** 처음 질문부터 갈래를 따라 이 단계까지 이어 물은 질문 */
        public List<String> questionsTo(int number) {
            List<String> path = new ArrayList<>();
            for (Integer step = number; step != null; step = parentOf(step)) {
                path.add(questions.get(step - 1));
            }
            return List.copyOf(path.reversed());
        }
    }

    public record SavedStep(String cypher, Map<String, Object> cypherParams, Integer resultCount, Instant askedAt) {
    }

    /** ready 결과를 만든 쿼리 (에이전트 명세 2절 [요청]). 둘 다 null일 수 있음 */
    public record ResultQuery(String cypher, Map<String, Object> cypherParams) {
    }
}
