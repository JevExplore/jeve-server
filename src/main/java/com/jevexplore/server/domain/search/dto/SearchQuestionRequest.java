package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * previousSessionId: 마지막으로 받은 ready의 sessionId. 처음 질문이거나 새 검색이면 null.
 * 이어 묻는 질문이 붙을 질문 기록은 서버가 previousSessionId로 찾음 (프론트가 기록 ID를 따로 안 보냄)
 */
public record SearchQuestionRequest(
        @Schema(description = "질문 (500자까지)", example = "SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람")
        // NUL(U+0000)은 PostgreSQL text에 못 넣어서 기록 저장이 500이 되니 400으로
        @NotBlank @Size(max = 500) @Pattern(regexp = "[^\\x00]*") String question,
        @Schema(description = "이어서 물을 때 마지막 ready 응답의 sessionId. 새 검색이면 null (새 질문 기록이 생김). "
                + "기록 ID(historyId)는 보내지 않음. 서버가 이 sessionId로 기록을 찾아 붙임",
                example = "s-1", nullable = true)
        @Size(max = 100) String previousSessionId
) {
}
