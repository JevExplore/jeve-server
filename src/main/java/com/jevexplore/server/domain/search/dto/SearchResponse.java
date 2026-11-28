package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jevexplore.server.global.support.CamelCaseKeys;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 에이전트 응답을 화면용 camelCase로 바꾼 것. status에 해당하는 칸만 내려감
 * - ready: sessionId, notes, shape, total, rows, context, people, evidence, followUps
 * - end: guide
 * - ask: sessionId, questions
 * shape, rows, context, people, evidence는 모양이 바뀔 수 있어서 값은 그대로 두고 키 이름만 안쪽까지 바꿈
 * (person_id → personId). top_n, days 같은 값은 안 바꿈
 * historyId: 이 질문이 남은 질문 기록 (ready, ask일 때). 결과 화면 주소에 씀 (이어 묻기는 sessionId로).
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
        List<Question> questions,
        Map<String, Object> context,
        List<Map<String, Object>> people,
        Map<String, Object> evidence,
        List<String> followUps,
        @io.swagger.v3.oas.annotations.media.Schema(requiredMode = io.swagger.v3.oas.annotations.media.Schema.RequiredMode.NOT_REQUIRED,
                description = "질문 기록 ID (결과 화면 주소용). end, 기록 저장 실패, 되묻기 세션 연결을 못 찾았을 때는 없음. "
                        + "없어도 검색 결과는 그대로 보여 주고 주소만 기록 없이 둠")
        UUID historyId
) {

    public SearchResponse withHistoryId(UUID id) {
        return new SearchResponse(status, sessionId, notes, guide, shape, total, rows, questions, context, people,
                evidence, followUps, id);
    }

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
                CamelCaseKeys.convertMap(agent.shape()),
                agent.total(),
                CamelCaseKeys.convertList(agent.rows()),
                agent.questions() == null ? null : agent.questions().stream().map(SearchResponse::toQuestion).toList(),
                CamelCaseKeys.convertMap(agent.context()),
                CamelCaseKeys.convertList(agent.people()),
                CamelCaseKeys.convertMap(agent.evidence()),
                agent.followUps(),
                null);
    }

    private static Question toQuestion(AgentSearchResponse.Question question) {
        List<Option> options = question.options().stream()
                .map(option -> new Option(option.label(), option.codes() == null || option.codes().isEmpty()))
                .toList();
        return new Question(question.id(), question.text(), question.multi(), options);
    }
}
