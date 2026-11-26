package com.jevexplore.server.domain.search.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.Map;

/** answers: questionId → 고른 보기 번호(0부터). 예: {"q1": [2]} */
public record SearchAnswerRequest(
        @NotBlank String sessionId,
        @NotEmpty Map<String, List<Integer>> answers
) {
}
