package com.jevexplore.server.domain.review.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 정규화가 끝난 이력에 검토 카드 열기. branch는 client_project, tech, role */
public record ReviewOpenRequest(
        @NotBlank @Size(max = 20) String rowId,
        @NotNull @Positive Long sourceRevision,
        @NotNull @Pattern(regexp = "^(client_project|tech|role)$") String branch
) {
}
