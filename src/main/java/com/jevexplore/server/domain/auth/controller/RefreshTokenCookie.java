package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.global.security.JwtProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * refresh token 쿠키. JS에서 못 읽게 HttpOnly, /api/v1/auth 아래 요청에만 붙음.
 * SameSite=Strict라 프론트와 API가 같은 사이트(localhost끼리, 같은 상위 도메인)여야 쿠키가 감
 */
@Component
@RequiredArgsConstructor
public class RefreshTokenCookie {

    public static final String NAME = "refresh_token";
    private static final String PATH = "/api/v1/auth";

    private final JwtProperties jwtProperties;

    /** remember가 false면 Max-Age 없이 세션 쿠키로. 브라우저를 닫으면 사라짐 (서버 쪽 토큰 만료는 같음) */
    public ResponseCookie create(String refreshToken, boolean remember) {
        ResponseCookie.ResponseCookieBuilder builder = base(refreshToken);
        if (remember) {
            builder.maxAge(jwtProperties.refreshTokenValidity());
        }
        return builder.build();
    }

    /** 브라우저에 남은 쿠키를 지우는 용도 (Max-Age=0) */
    public ResponseCookie expire() {
        return base("").maxAge(0).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(PATH);
    }
}
