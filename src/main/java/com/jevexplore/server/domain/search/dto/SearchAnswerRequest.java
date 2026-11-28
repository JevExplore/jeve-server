package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * answers: questionId → 고른 보기 번호(0부터). 예: {"q1": [2]}
 * null, 음수 번호는 에이전트까지 가면 422 → COMMON500이 되니 여기서 400으로 막음
 * historyId: ask 응답에서 받은 historyId. 보내면 결과가 나왔을 때 그 기록의 결과 인원을 바꿈
 */
public record SearchAnswerRequest(
        @Schema(description = "ask 응답의 sessionId")
        @NotBlank @Size(max = 100) String sessionId,
        @Schema(description = "questionId → 고른 보기 번호(0부터)", example = "{\"q1\": [2]}")
        @NotEmpty Map<@NotBlank String, @NotEmpty List<@NotNull @PositiveOrZero Integer>> answers,
        @Schema(description = "ask 응답의 historyId (질문 기록에 결과 인원을 남김)", nullable = true)
        UUID historyId
) {
}
