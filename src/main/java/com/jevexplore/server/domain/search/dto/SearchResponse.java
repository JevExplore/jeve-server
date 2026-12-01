package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jevexplore.server.global.support.CamelCaseKeys;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 에이전트 응답을 화면용 camelCase로 바꾼 것. status에 해당하는 칸만 내려감
 * - ready: sessionId, notes, shape, total, rows, columns, context, people, evidence, followUps
 * - end: guide
 * shape, rows, context, people, evidence는 모양이 바뀔 수 있어서 값은 그대로 두고 키 이름만 안쪽까지 바꿈
 * (person_id → personId). top_n, days 같은 값은 안 바꿈
 * columns는 rows 칸 이름이라 값이지만 rows 키와 같은 규칙으로 바꿈 (화면이 columns 이름으로 rows 칸을 찾게).
 * 바꾼 이름이 겹치는 표는 columns, rows 맨 위 키 둘 다 원래 이름으로 둠 (값 유실 방지).
 * Text2Cypher 답(table, value)에만 있음. total이 null(전체 수 모름)이면 칸이 빠짐
 * historyId: 이 질문이 남은 질문 기록 (ready일 때). 결과 화면 주소에 씀 (이어 묻기는 sessionId로).
 * end면 기록 안 남아서 없음. 기록 저장이 실패했을 때도 없으니 프론트는 없을 때도 결과를 보여 줘야 함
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
        List<String> columns,
        Map<String, Object> context,
        List<Map<String, Object>> people,
        Map<String, Object> evidence,
        List<String> followUps,
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.NOT_REQUIRED,
                description = "질문 기록 ID (결과 화면 주소용). end이거나 기록 저장이 실패했을 때는 없음. "
                        + "없어도 검색 결과는 그대로 보여 주고 주소만 기록 없이 둠")
        UUID historyId
) {

    public SearchResponse withHistoryId(UUID id) {
        return new SearchResponse(status, sessionId, notes, guide, shape, total, rows, columns, context,
                people, evidence, followUps, id);
    }

    public static SearchResponse from(AgentSearchResponse agent) {
        List<String> camelColumns = agent.columns() == null ? null
                : agent.columns().stream().map(CamelCaseKeys::convertKey).toList();
        // 바꾼 이름이 겹치면(project_count_2025, project_count2025 → projectCount2025) 이 표는 칸 이름을 안 바꿈.
        // 바꾸면 rows에서 두 칸이 한 키로 합쳐져 값 하나가 사라짐
        boolean collides = camelColumns != null && new HashSet<>(camelColumns).size() < camelColumns.size();
        return new SearchResponse(
                agent.status(),
                agent.sessionId(),
                agent.notes(),
                agent.guide(),
                CamelCaseKeys.convertMap(agent.shape()),
                agent.total(),
                collides ? CamelCaseKeys.convertValuesOnly(agent.rows()) : CamelCaseKeys.convertList(agent.rows()),
                collides ? agent.columns() : camelColumns,
                CamelCaseKeys.convertMap(agent.context()),
                CamelCaseKeys.convertList(agent.people()),
                CamelCaseKeys.convertMap(agent.evidence()),
                agent.followUps(),
                null);
    }
}
