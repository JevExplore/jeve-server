package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.dto.LoginRequest;
import com.jevexplore.server.domain.auth.dto.LoginResponse;
import com.jevexplore.server.domain.auth.dto.LoginResult;
import com.jevexplore.server.domain.auth.service.AuthService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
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
@Tag(name = "인증", description = "로그인, 토큰 재발급, 로그아웃")
@SecurityRequirements
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final RefreshTokenCookie refreshTokenCookie;

    @Operation(summary = "로그인",
            description = "성공하면 refresh_token 쿠키(HttpOnly)도 같이 내려감. "
                    + "app.auth.session-refresh-cookie가 켜져 있고 remember=false면 세션 쿠키, 그 밖에는 14일 쿠키 (기본 켜짐). "
                    + "실패하면 401 AUTH4001. 15분 안에 같은 아이디 + IP로 5번, 같은 아이디로 20번 넘게 시도하면 "
                    + "429 AUTH4291 (비밀번호가 맞아도)")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request,
                                                            HttpServletRequest servletRequest) {
        // server.forward-headers-strategy=native라 ingress 뒤에서도 X-Forwarded-For의 실제 접속 IP
        return withRefreshCookie(authService.login(request, servletRequest.getRemoteAddr()));
    }

    @Operation(summary = "토큰 재발급", description = "refresh_token 쿠키로 access token 재발급. refresh token도 새로 바뀜. 쿠키가 없거나 만료·폐기됐으면 401 AUTH4002")
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<LoginResponse>> refresh(
            @CookieValue(name = RefreshTokenCookie.NAME, required = false) String refreshToken) {
        return withRefreshCookie(authService.refresh(refreshToken));
    }

    @Operation(summary = "로그아웃", description = "refresh token 폐기하고 쿠키 삭제. access token이 만료됐어도 호출 가능. result는 null. "
            + "access token은 서버가 못 지워서 만료 전까지 통함 → 프론트가 들고 있는 access token도 같이 지워야 함 (공용 PC). "
            + "재발급과 로그아웃이 같은 쿠키로 같이 나가면, 로그아웃 응답의 쿠키 삭제 뒤에 재발급 응답의 새 쿠키가 들어와서 "
            + "로그인 상태가 남을 수 있음. 쿠키가 지워지는 순서여도 재발급이 먼저 처리됐으면 새 refresh token은 서버에 유효하게 남음 "
            + "→ 로그아웃을 시작하면 새 재발급을 막고, 진행 중인 재발급이 끝나면(성공이든 실패든) 그다음 로그아웃 호출. "
            + "재발급이 실패해도 예전 쿠키가 살아 있을 수 있어서 로그아웃은 꼭 부름")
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
                .header(HttpHeaders.SET_COOKIE,
                        refreshTokenCookie.create(result.refreshToken(), result.remember()).toString())
                .body(ApiResponse.onSuccess(result.response()));
    }
}
