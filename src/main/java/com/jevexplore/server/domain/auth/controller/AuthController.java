package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.dto.LoginRequest;
import com.jevexplore.server.domain.auth.dto.LoginResponse;
import com.jevexplore.server.domain.auth.dto.LoginResult;
import com.jevexplore.server.domain.auth.service.AuthService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 여기 API는 전부 토큰 없이 호출해서 Swagger 전역 Bearer 요구를 뺌 (자물쇠 표시 안 함) */
@SecurityRequirements
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final RefreshTokenCookie refreshTokenCookie;

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request) {
        return withRefreshCookie(authService.login(request));
    }

    /** 쿠키가 없거나 만료·폐기된 토큰이면 401 AUTH4002 */
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<LoginResponse>> refresh(
            @CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken) {
        return withRefreshCookie(authService.refresh(refreshToken));
    }

    /** access token이 만료됐어도 로그아웃은 되게 토큰 없이 허용. result는 null */
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookie.expire().toString())
                .body(ApiResponse.onSuccess(null));
    }

    private ResponseEntity<ApiResponse<LoginResponse>> withRefreshCookie(LoginResult result) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshTokenCookie.create(result.refreshToken()).toString())
                .body(ApiResponse.onSuccess(result.response()));
    }
}
