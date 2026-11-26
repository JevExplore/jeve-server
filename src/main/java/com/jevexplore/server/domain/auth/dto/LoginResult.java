package com.jevexplore.server.domain.auth.dto;

/** 로그인·재발급 결과. response는 body로, refreshToken은 컨트롤러에서 HttpOnly 쿠키로 내려감 */
public record LoginResult(
        LoginResponse response,
        String refreshToken
) {

    @Override
    public String toString() {
        return "LoginResult[response=" + response + ", refreshToken=****]";
    }
}
