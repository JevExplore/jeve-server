package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 너무 긴 입력은 400. BCrypt 72바이트 제한은 AuthService에서 바이트 기준으로 따로 봄.
 * remember: '로그인 상태 유지'. false면 refresh 쿠키를 세션 쿠키로 줌 (브라우저 닫으면 사라짐).
 * 안 보내면 true (remember를 안 보내던 client 배포 전 동작 그대로)
 */
public record LoginRequest(
        @Schema(description = "로그인 아이디", example = "user")
        @NotBlank @Size(max = 100) String loginId,
        @Schema(description = "비밀번호 (100자, 72바이트까지)", example = "********")
        @NotBlank @Size(max = 100) String password,
        @Schema(description = "로그인 상태 유지. false면 refresh 쿠키가 세션 쿠키(브라우저 닫으면 사라짐). 안 보내면 true", example = "true", nullable = true)
        Boolean remember
) {

    public boolean rememberOrDefault() {
        return remember == null || remember;
    }

    /** 요청 로깅을 붙여도 비밀번호가 찍히지 않게 */
    @Override
    public String toString() {
        return "LoginRequest[loginId=" + loginId + ", password=****, remember=" + remember + "]";
    }
}
