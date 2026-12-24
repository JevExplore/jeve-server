package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/** 검색 홈과 안내에 보여 줄 예시 질문 (#182) */
public record SearchExamplesResponse(
        @Schema(description = "그래프에 있는 이름으로 만든 질문 0~3개. 날마다 바뀜", example = "[\"PM 해 본 사람\"]")
        List<String> questions
) {

    public static SearchExamplesResponse from(Map<String, Object> agent) {
        return new SearchExamplesResponse(agent.get("questions") instanceof List<?> questions
                ? questions.stream().filter(String.class::isInstance).map(String.class::cast).toList()
                : List.of());
    }
}
