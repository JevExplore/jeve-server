package com.jevexplore.server.domain.auth.dto;

import jakarta.validation.constraints.NotNull;

/** false면 막음, true면 다시 열어 줌 */
public record AdminUserActiveRequest(@NotNull Boolean active) {
}
