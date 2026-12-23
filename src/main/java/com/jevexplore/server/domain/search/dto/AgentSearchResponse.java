package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * 검색 에이전트 원본 응답(snake_case). status마다 오는 칸이 다름
 * - ready: session_id, notes, shape, total, rows, columns, context, people, evidence, follow_ups (docs/search-agent-api.md 2절)
 * - end: reason(jeve-graphdb#211), guide, not_found (jeve-graphdb#81)
 * rows는 shape.type마다 칸이 달라서 Map으로 받음
 * columns: Text2Cypher 답(shape.type table, value)의 칸 이름 순서 (2-1). 조건 블록 답에는 없음
 * total: Text2Cypher가 전체 수를 세다 시간이 모자라면 null
 * cypher, cypher_params: ready 결과를 만든 마지막 쿼리 (명세 2-4 [요청]). 질문 기록에만 저장하고 화면엔 안 내려감.
 * 에이전트가 아직 안 줘서 지금은 늘 null
 * periods: 기간 필터 프리셋(all, y1, y3, y5)별 {from, to, total, rows} (jeve-graphdb#186). 못 쓰면 null.
 * 기간을 골라 다시 연 응답도 null
 * period_unavailable: 기간 필터를 못 쓰는 이유 (no_history | asked_period | not_parameterized)
 * conditions: 결과가 0명일 때 하나씩 빼 볼 수 있는 조건 {key, label, total} (jeve-graphdb#212). 답이 있으면 빈 배열
 * question: 조건 빼기(/search/refine) 응답에만. 질문 기록에 남길 말 ("Kafka 조건 빼기")
 */
public record AgentSearchResponse(
        String status,
        @JsonProperty("session_id") String sessionId,
        List<String> notes,
        String reason,
        String guide,
        @JsonProperty("not_found") List<Map<String, Object>> notFound,
        Map<String, Object> shape,
        Long total,
        List<Map<String, Object>> rows,
        List<String> columns,
        Map<String, Object> context,
        List<Map<String, Object>> people,
        Map<String, Object> evidence,
        @JsonProperty("follow_ups") List<String> followUps,
        String cypher,
        @JsonProperty("cypher_params") Map<String, Object> cypherParams,
        Map<String, Object> periods,
        @JsonProperty("period_unavailable") String periodUnavailable,
        List<Map<String, Object>> conditions,
        String question
) {
}
