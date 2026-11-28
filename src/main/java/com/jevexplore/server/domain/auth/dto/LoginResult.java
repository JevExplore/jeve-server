package com.jevexplore.server.domain.auth.dto;

/**
 * 로그인·재발급 결과. response는 body로, refreshToken은 컨트롤러에서 HttpOnly 쿠키로 내려감.
 * remember가 false면 쿠키를 세션 쿠키로 (재발급 때도 처음 로그인 선택 그대로)
 */
public record LoginResult(
        LoginResponse response,
        String refreshToken,
        boolean remember
) {

    @Override
    public String toString() {
        return "LoginResult[response=" + response + ", refreshToken=****, remember=" + remember + "]";
    }
}
