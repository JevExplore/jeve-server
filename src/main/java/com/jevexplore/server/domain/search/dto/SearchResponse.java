package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 에이전트 응답을 화면용 camelCase로 바꾼 것. status에 해당하는 칸만 내려감
 * - ready: sessionId, notes, shape, total, rows
 * - end: guide
 * - ask: sessionId, questions
 * shape, rows는 모양마다 칸이 달라서 값은 그대로 두고 키 이름만 바꿈 (person_id → personId).
 * top_n, days 같은 값은 안 바꿈
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SearchResponse(
        String status,
        String sessionId,
        List<String> notes,
        String guide,
        Map<String, Object> shape,
        Long total,
        List<Map<String, Object>> rows,
        List<Question> questions
) {

    public record Question(String questionId, String text, boolean multi, List<Option> options) {
    }

    /** 화면은 "없음" 보기인지만 알면 돼서 codes 대신 isNone만 보냄 */
    public record Option(String label, boolean isNone) {
    }

    public static SearchResponse from(AgentSearchResponse agent) {
        return new SearchResponse(
                agent.status(),
                agent.sessionId(),
                agent.notes(),
                agent.guide(),
                agent.shape() == null ? null : toCamelKeys(agent.shape()),
                agent.total(),
                agent.rows() == null ? null : agent.rows().stream().map(SearchResponse::toCamelKeys).toList(),
                agent.questions() == null ? null : agent.questions().stream().map(SearchResponse::toQuestion).toList());
    }

    private static Question toQuestion(AgentSearchResponse.Question question) {
        List<Option> options = question.options().stream()
                .map(option -> new Option(option.label(), option.codes() == null || option.codes().isEmpty()))
                .toList();
        return new Question(question.id(), question.text(), question.multi(), options);
    }

    /** aggregate 결과 없음의 {"value": null}처럼 null 값도 그대로 둠 */
    private static Map<String, Object> toCamelKeys(Map<String, Object> source) {
        Map<String, Object> converted = new LinkedHashMap<>();
        source.forEach((key, value) -> converted.put(toCamel(key), value));
        return converted;
    }

    private static String toCamel(String snake) {
        StringBuilder camel = new StringBuilder(snake.length());
        boolean upperNext = false;
        for (char c : snake.toCharArray()) {
            if (c == '_') {
                upperNext = true;
                continue;
            }
            camel.append(upperNext ? Character.toUpperCase(c) : c);
            upperNext = false;
        }
        return camel.toString();
    }
}
