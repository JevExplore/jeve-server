package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** false면 막음, true면 다시 열어 줌 */
public record AdminUserActiveRequest(
        @Schema(description = "false면 막음, true면 다시 열기. 막힌 동안은 access token, refresh token 모두 거절. "
                + "막기 전에 받은 refresh token은 다시 열어도 계속 거절이라 다시 로그인해야 함. "
                + "막기 전에 받은 access token을 다시 연 뒤에도 거절하려면 버전 검사(ACCESS_VERSION_CHECK_ENABLED)가 켜져 있어야 함",
                example = "false")
        @NotNull Boolean active) {
}
