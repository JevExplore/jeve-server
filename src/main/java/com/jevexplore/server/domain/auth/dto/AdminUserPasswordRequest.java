package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 비밀번호 초기화. 12자 이상, 72바이트 이하 */
public record AdminUserPasswordRequest(
        @Schema(description = "새 비밀번호 직접 입력. 12자 이상, UTF-8 72바이트 이하. "
                + "초기화 전 refresh token으로는 재발급 안 됨. 초기화 전 access token은 버전 검사(ACCESS_VERSION_CHECK_ENABLED)가 켜진 환경에서만 바로 거절, 꺼져 있으면 만료까지 통함",
                format = "password", example = "<직접 입력>")
        @NotBlank @Size(min = 12, max = 100) String password) {

    @Override
    public String toString() {
        return "AdminUserPasswordRequest[password=****]";
    }
}
