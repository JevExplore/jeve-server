package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** false면 막음, true면 다시 열어 줌 */
public record AdminUserActiveRequest(
        @Schema(description = "false면 막음(그 계정 토큰 전부 끊김), true면 다시 열기", example = "false")
        @NotNull Boolean active) {
}
