package com.jevexplore.server.domain.search.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;

/**
 * answers: questionId → 고른 보기 번호(0부터). 예: {"q1": [2]}
 * null, 음수 번호는 에이전트까지 가면 422 → COMMON500이 되니 여기서 400으로 막음
 */
public record SearchAnswerRequest(
        @NotBlank @Size(max = 100) String sessionId,
        @NotEmpty Map<@NotBlank String, @NotEmpty List<@NotNull @PositiveOrZero Integer>> answers
) {
}
