package com.jevexplore.server.domain.search.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** previousSessionId: 마지막으로 받은 ready의 sessionId. 처음 질문이거나 새 검색이면 null */
public record SearchQuestionRequest(
        @NotBlank @Size(max = 500) String question,
        @Size(max = 100) String previousSessionId
) {
}
