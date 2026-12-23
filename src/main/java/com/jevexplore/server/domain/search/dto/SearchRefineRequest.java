package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 결과가 0명일 때 받은 조건 하나를 빼고 다시 검색 (#180) */
public record SearchRefineRequest(
        @Schema(description = "conditions를 준 ready 응답의 sessionId", example = "s-1")
        @NotBlank @Size(max = 100) String sessionId,
        @Schema(description = "뺄 조건. 그 응답 conditions의 key", example = "0.tech")
        @NotBlank @Size(max = 32) String remove
) {
}
