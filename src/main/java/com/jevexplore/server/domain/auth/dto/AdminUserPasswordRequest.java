package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 비밀번호 초기화. 12자 이상, 72바이트 이하 */
public record AdminUserPasswordRequest(
        @Schema(description = "새 비밀번호 12자 이상, 72바이트 이하. 바꾸면 그 계정 토큰 전부 끊김", example = "************")
        @NotBlank @Size(min = 12, max = 100) String password) {

    @Override
    public String toString() {
        return "AdminUserPasswordRequest[password=****]";
    }
}
