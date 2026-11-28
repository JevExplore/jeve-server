package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * previousSessionId: 마지막으로 받은 ready의 sessionId. 처음 질문이거나 새 검색이면 null.
 * historyId: 이어 묻는 질문이면 처음 응답에서 받은 historyId. 새 검색이면 null (새 질문 기록이 생김)
 */
public record SearchQuestionRequest(
        @Schema(description = "질문 (500자까지)", example = "SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람")
        @NotBlank @Size(max = 500) String question,
        @Schema(description = "이어서 물을 때 마지막 ready 응답의 sessionId. 새 검색이면 null", nullable = true)
        @Size(max = 100) String previousSessionId,
        @Schema(description = "이어서 물을 때 같은 질문 기록에 붙이려고 보내는 historyId. 새 검색이면 null (새 기록이 생김)",
                nullable = true)
        UUID historyId
) {
}
