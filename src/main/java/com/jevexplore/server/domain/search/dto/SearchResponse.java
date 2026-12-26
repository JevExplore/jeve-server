package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jevexplore.server.global.support.CamelCaseKeys;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 에이전트 응답을 화면용 camelCase로 바꾼 것. status에 해당하는 칸만 내려감
 * - ready: sessionId, notes, shape, total, rows, columns, context, people, evidence, order, orders, suggestions, conditions, near
 * - end: reason, guide, notFound (jeve-graphdb#81, #211)
 * shape, rows, context, people, evidence, notFound는 모양이 바뀔 수 있어서 값은 그대로 두고 키 이름만 안쪽까지 바꿈
 * (person_id → personId). top_n, days 같은 값은 안 바꿈
 * columns는 rows 칸 이름이라 값이지만 rows 키와 같은 규칙으로 바꿈 (화면이 columns 이름으로 rows 칸을 찾게).
 * 바꾼 이름이 겹치는 표는 columns, rows 맨 위 키 둘 다 원래 이름으로 둠 (값 유실 방지).
 * Text2Cypher 답(table, value)에만 있음. total이 null(전체 수 모름)이면 칸이 빠짐
 * periods: 기간 필터 프리셋(all, y1, y3, y5)별 {from, to, total, rows} (#170). rows는 위 rows와 같은 규칙으로 키를 바꿈.
 * periodUnavailable: 기간 필터를 못 쓰는 이유. 값(no_history 등)은 안 바꿈
 * historyId: 이 질문이 남은 질문 기록 (ready일 때). 결과 화면 주소에 씀 (이어 묻기는 sessionId로).
 * end면 기록 안 남아서 없음. 기록 저장이 실패했을 때도 없으니 프론트는 없을 때도 결과를 보여 줘야 함
 * orders, suggestions, conditions: 누르면 LLM 없이 다시 검색하는 버튼 (정렬 기준, 더할 조건, 빼거나 넓힐 조건. #180, #182)
 * near: 조건이 하나만 안 맞는 사람. question: 버튼으로 다시 검색한 질문 이름
 * questions: 결과 다시 열기(#145)에서만. 처음 질문부터 갈래를 따라 이어 물은 순서, 마지막이 이 결과의 질문.
 * steps, selectedStep: 기록에 저장된 결과면 늘 있음. 화면이 질문 기록을 갈래로 그리는 데 씀 (#184)
 */
@Schema(description = "자연어 검색 응답. status(ready | end)에 따라 해당하는 칸만 내려감")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SearchResponse(
        @Schema(description = "응답 상태. ready(검색 결과) 또는 end(검색 불가 안내)", allowableValues = {"ready", "end"}, example = "ready")
        String status,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "검색 세션 ID (ready일 때). 이어 묻기 시 previousSessionId로 보냄", example = "s-1")
        String sessionId,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "질문 해석·조건 안내 문구 (ready일 때)")
        List<String> notes,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "검색하지 못한 사유 (end일 때). 화면 안내를 고르는 값. empty(결과 0건), not_found(목록에 없는 이름), "
                        + "no_data(데이터에 없는 정보), no_condition(조건 없음), off_topic(인재 검색과 무관), blocked(지시를 바꾸려는 질문), "
                        + "too_complex(조회로 못 바꿈), timeout(시간 초과). 모르면 칸이 빠짐",
                allowableValues = {"empty", "not_found", "no_data", "no_condition", "off_topic", "blocked", "too_complex", "timeout"},
                example = "not_found")
        String reason,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "검색할 수 없는 이유 안내 문구 (end일 때)", example = "'몽고'에 맞는 항목이 목록에 없어서 검색할 수 없어요.")
        String guide,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "질문에서 찾지 못한 표현 목록 (end일 때, [{field, text, spans: [{start, end}]}]). "
                        + "spans는 원문 질문의 유니코드 코드 포인트 기준 [start, end). 다른 이유로 끝난 end는 빈 배열이거나 없음")
        List<Map<String, Object>> notFound,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "결과 모양 메타 ({type: find | top_n | count | aggregate | group_count | table | value, ...})")
        Map<String, Object> shape,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "결과 전체 수 (rows가 잘렸어도 전체). find·top_n은 사람 수, group_count는 그룹 수, count·aggregate는 1. "
                        + "Text2Cypher(table, value)가 전체 수를 못 세면 칸이 빠짐 (그때는 500건 이상)", example = "3")
        Long total,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "결과 행 배열 (shape.type마다 키 구조가 다름, 키는 camelCase)")
        List<Map<String, Object>> rows,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "Text2Cypher(table, value) 결과의 컬럼 순서 (rows 키와 같은 규칙)")
        List<String> columns,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "검색 조건 맥락 (사업·고객사·필터 초기값 등)")
        Map<String, Object> context,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "결과 인물 요약 목록 (find, top_n 결과에서만)")
        List<Map<String, Object>> people,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "근거 서브그래프 ({nodes, edges, paths?})")
        Map<String, Object> evidence,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "사람 줄의 순서 (ready일 때). recommended(추천순), experience(고른 값의 경험순), hire(입사일순), career(경력순), "
                        + "question(질문이 정한 순서), name(이름순). recommended와 experience는 rows 줄마다 reasons(이유 두 개까지)와 "
                        + "weak(약한 점 또는 null)가 있음. 사람 목록이 아니면 칸이 빠짐",
                example = "recommended")
        String order,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "고를 수 있는 정렬 기준 (ready일 때, [{key, label, selected}]). key를 POST /search/refine의 order로 보내면 순서만 바꿔 다시 줌. "
                        + "사람 찾기가 아니거나 고를 것이 없으면 빈 배열")
        List<Map<String, Object>> orders,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "결과가 5명 이상일 때 더해 볼 조건 (ready일 때, [{key, label, total}]). total은 더했을 때 남는 인원. "
                        + "key를 POST /search/refine의 add로 보내면 더하고 다시 검색함. 없으면 빈 배열")
        List<Map<String, Object>> suggestions,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "기간 필터 프리셋별 결과 (ready일 때). {all, y1, y3, y5}마다 {from, to, total, rows}. "
                        + "최근 N년은 기준일 연도 - N년 1월 1일 ~ 기준일 연도 12월 31일, all은 from, to가 null. "
                        + "rows는 위 rows와 같은 모양이고 100줄까지. personIds는 그 기간에 맞은 사람 id 전체(100줄로 자르기 전), "
                        + "다 모르면 null. 시간 안에 못 만든 기간은 그 칸만 null. "
                        + "기간 필터를 못 쓰거나 기간을 골라 다시 연 응답이면 칸이 빠짐")
        Map<String, Object> periods,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "기간 필터를 못 쓰는 이유. no_history(참여 조건 없는 질문), asked_period(질문에 기간이 있음), "
                        + "not_parameterized(기간을 넣을 수 없는 Text2Cypher 결과). 쓸 수 있으면 칸이 빠짐",
                allowableValues = {"no_history", "asked_period", "not_parameterized"})
        String periodUnavailable,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "찾은 사람이 5명 미만일 때 하나씩 빼거나 넓혀 볼 수 있는 조건 (ready일 때, [{key, label, broader, total}]). "
                        + "세는 답과 순위는 0명일 때만. total은 그 조건만 풀었을 때의 인원. broader가 있으면 빼는 대신 그 도메인으로 넓히는 것. "
                        + "key를 POST /search/refine의 remove로 보내면 풀고 다시 검색함. 답이 충분하거나 뺄 조건이 없으면 빈 배열")
        List<Map<String, Object>> conditions,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "조건이 하나만 안 맞는 사람 (ready일 때, [{personId, personName, missing, reasons, weak, busy}]). "
                        + "missing은 안 맞는 조건으로 conditions의 key. 6명까지. busy는 지금 하는 일로, 없으면 null이고 아직 모르면 칸이 빠짐")
        List<Map<String, Object>> near,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "버튼으로 다시 검색한 응답에서만. 질문 기록과 화면 제목에 쓰는 말", example = "Kafka 조건 빼기")
        String question,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "질문 기록 ID (결과 화면 주소용). end이거나 기록 저장이 실패했을 때는 없음. "
                        + "없어도 검색 결과는 그대로 보여 주고 주소만 기록 없이 둠")
        UUID historyId,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "이 결과까지 이어 물은 질문 (결과 다시 열기에서만). 처음 질문부터 갈래를 따라온 순서, 마지막이 이 결과의 질문. "
                        + "질문 보내기 응답에는 없음",
                example = "[\"KEPLA 같이 한 사람\", \"이 중 Java 쓴 사람\"]")
        List<String> questions,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "기록 전체 단계 (다른 탭에서 물은 것 포함). 기록에 저장된 결과면 질문 보내기, 버튼으로 다시 검색, 다시 열기 모두에 있음. "
                        + "parentStep은 이어 물은 앞 단계 번호이고 처음 질문이면 null. 같은 앞 단계가 둘 이상이면 거기서 갈라진 것. "
                        + "replayable은 재현 요청 가능 여부이며, 실행 중 에이전트가 거절할 수 있음")
        List<HistoryStepResponse> steps,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, description = "이 결과의 단계 번호 (1부터). 기록에 저장되지 않았으면 없음")
        Integer selectedStep,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED,
                description = "이 결과에서 이어 물으면 같은 기록에 남는지. 지난 단계에서도 갈래로 남아서 기록에 저장된 결과면 늘 true")
        Boolean canFollowUp
) {

    public SearchResponse withHistoryId(UUID id) {
        return new SearchResponse(status, sessionId, notes, reason, guide, notFound, shape, total, rows, columns, context,
                people, evidence, order, orders, suggestions, periods, periodUnavailable, conditions, near, question, id, questions, steps, selectedStep, canFollowUp);
    }

    public SearchResponse withQuestions(List<String> list) {
        return new SearchResponse(status, sessionId, notes, reason, guide, notFound, shape, total, rows, columns, context,
                people, evidence, order, orders, suggestions, periods, periodUnavailable, conditions, near, question,
                historyId, list, steps, selectedStep, canFollowUp);
    }

    /** 기록에 저장된 단계. 어느 단계에서든 이어 물을 수 있어서 canFollowUp은 늘 true */
    public SearchResponse withSteps(List<HistoryStepResponse> list, int step) {
        return new SearchResponse(status, sessionId, notes, reason, guide, notFound, shape, total, rows, columns, context,
                people, evidence, order, orders, suggestions, periods, periodUnavailable, conditions, near, question,
                historyId, questions, list, step, true);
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
                agent.reason(),
                agent.guide(),
                CamelCaseKeys.convertList(agent.notFound()),
                CamelCaseKeys.convertMap(agent.shape()),
                agent.total(),
                rowsOf(agent.rows(), collides),
                collides ? agent.columns() : camelColumns,
                CamelCaseKeys.convertMap(agent.context()),
                CamelCaseKeys.convertList(agent.people()),
                CamelCaseKeys.convertMap(agent.evidence()),
                agent.order(),
                CamelCaseKeys.convertList(agent.orders()),
                CamelCaseKeys.convertList(agent.suggestions()),
                periodsOf(agent.periods(), collides),
                agent.periodUnavailable(),
                CamelCaseKeys.convertList(agent.conditions()),
                CamelCaseKeys.convertList(agent.near()),
                agent.question(),
                null, null, null, null, null);
    }

    private static List<Map<String, Object>> rowsOf(List<Map<String, Object>> rows, boolean collides) {
        return collides ? CamelCaseKeys.convertValuesOnly(rows) : CamelCaseKeys.convertList(rows);
    }

    /**
     * 기간별 결과. 칸 이름(all, from, to, total, rows)은 그대로고 rows만 위 rows와 같은 규칙으로 바꿈.
     * person_ids(자르기 전 전체 사람 id)는 personIds로 이름만 바꾸고 값은 그대로
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> periodsOf(Map<String, Object> periods, boolean collides) {
        if (periods == null) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        periods.forEach((key, value) -> {
            if (!(value instanceof Map<?, ?> period)) {
                out.put(key, null);  // 시간 안에 못 만든 기간
                return;
            }
            Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) period);
            if (copy.get("rows") instanceof List<?> rows) {
                copy.put("rows", rowsOf((List<Map<String, Object>>) rows, collides));
            }
            if (copy.containsKey("person_ids")) {
                copy.put("personIds", copy.remove("person_ids"));
            }
            out.put(key, copy);
        });
        return out;
    }
}
