package com.jevexplore.server.domain.review.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 정규화가 끝난 이력에 검토 카드 열기. branch는 client_project, tech, role */
public record ReviewOpenRequest(
        @Schema(description = "정규화가 끝난 이력 행 ID", example = "W000123")
        @NotBlank @Size(max = 20) String rowId,
        @Schema(description = "그 행의 원천 revision", example = "1")
        @NotNull @Positive Long sourceRevision,
        @Schema(description = "검토 갈래: client_project, tech, role", example = "tech")
        @NotNull @Pattern(regexp = "^(client_project|tech|role)$") String branch
) {
}
