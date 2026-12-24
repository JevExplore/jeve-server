package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * 검색 에이전트 원본 응답(snake_case). status마다 오는 칸이 다름
 * - ready: session_id, notes, shape, total, rows, columns, context, people, evidence (docs/search-agent-api.md 2절)
 * - end: reason(jeve-graphdb#211), guide, not_found (jeve-graphdb#81)
 * rows는 shape.type마다 칸이 달라서 Map으로 받음
 * columns: Text2Cypher 답(shape.type table, value)의 칸 이름 순서 (2-1). 조건 블록 답에는 없음
 * total: Text2Cypher가 전체 수를 세다 시간이 모자라면 null
 * cypher, cypher_params: ready 결과를 만든 마지막 쿼리 (명세 2-4 [요청]). 질문 기록에만 저장하고 화면엔 안 내려감.
 * 에이전트가 아직 안 줘서 지금은 늘 null
 * periods: 기간 필터 프리셋(all, y1, y3, y5)별 {from, to, total, rows} (jeve-graphdb#186). 못 쓰면 null.
 * 기간을 골라 다시 연 응답도 null
 * period_unavailable: 기간 필터를 못 쓰는 이유 (no_history | asked_period | not_parameterized)
 * order: 줄의 순서 이름 (recommended, name 등). 추천순이면 사람 줄마다 reasons, weak가 있음 (jeve-graphdb#215)
 * orders: 고를 수 있는 정렬 기준 {key, label, selected}, suggestions: 결과가 많을 때 더해 볼 조건 {key, label, total} (jeve-graphdb#222)
 * conditions: 결과가 5명 미만일 때 하나씩 빼거나 넓혀 볼 수 있는 조건 {key, label, broader, total} (jeve-graphdb#212). 답이 충분하면 빈 배열
 * near: 조건이 하나만 안 맞는 사람. missing이 conditions의 key
 * question: /search/refine 응답에만. 질문 기록에 남길 말 ("Kafka 조건 빼기", "이름순으로 보기")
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
        String order,
        List<Map<String, Object>> orders,
        List<Map<String, Object>> suggestions,
        String cypher,
        @JsonProperty("cypher_params") Map<String, Object> cypherParams,
        Map<String, Object> periods,
        @JsonProperty("period_unavailable") String periodUnavailable,
        List<Map<String, Object>> conditions,
        List<Map<String, Object>> near,
        String question
) {
}
