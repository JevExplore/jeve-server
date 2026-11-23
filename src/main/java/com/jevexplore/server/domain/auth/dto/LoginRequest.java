package com.jevexplore.server.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 너무 긴 입력은 400. BCrypt 72바이트 제한은 AuthService에서 바이트 기준으로 따로 봄 */
public record LoginRequest(
        @NotBlank @Size(max = 100) String loginId,
        @NotBlank @Size(max = 100) String password
) {

    /** 요청 로깅을 붙여도 비밀번호가 찍히지 않게 */
    @Override
    public String toString() {
        return "LoginRequest[loginId=" + loginId + ", password=****]";
    }
}
