package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * 검색 에이전트 원본 응답(snake_case). status마다 오는 칸이 다름
 * - ready: session_id, notes, shape, total, rows, columns, context, people, evidence, follow_ups (docs/search-agent-api.md 2절)
 * - end: guide
 * - ask: session_id, questions
 * rows는 shape.type마다 칸이 달라서 Map으로 받음
 * columns: Text2Cypher 답(shape.type table, value)의 칸 이름 순서 (2-1). 조건 블록 답에는 없음
 * total: Text2Cypher가 전체 수를 세다 시간이 모자라면 null
 */
public record AgentSearchResponse(
        String status,
        @JsonProperty("session_id") String sessionId,
        List<String> notes,
        String guide,
        Map<String, Object> shape,
        Long total,
        List<Map<String, Object>> rows,
        List<String> columns,
        List<Question> questions,
        Map<String, Object> context,
        List<Map<String, Object>> people,
        Map<String, Object> evidence,
        @JsonProperty("follow_ups") List<String> followUps
) {

    public record Question(String id, String text, boolean multi, List<Option> options) {
    }

    /** codes가 빈 배열이면 "없음" 보기 */
    public record Option(String label, List<String> codes) {
    }
}
