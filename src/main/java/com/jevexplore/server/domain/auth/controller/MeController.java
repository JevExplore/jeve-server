package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.dto.MeResponse;
import com.jevexplore.server.domain.auth.service.MeService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "내 정보", description = "지금 로그인한 사람")
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

    private final MeService meService;

    @Operation(summary = "내 정보",
            description = "화면 이름·역할 표시용. USER, ADMIN 모두 호출 가능. "
                    + "토큰이 없거나 만료됐거나 계정이 막혔으면 401 AUTH4003 (프론트는 refresh 한 번 시도). "
                    + "토큰 버전 검사(ACCESS_VERSION_CHECK_ENABLED)가 켜진 환경이면 비밀번호 초기화·막기 전에 받은 토큰도 401 AUTH4003")
    @GetMapping
    public ApiResponse<MeResponse> me(JwtAuthenticationToken authentication) {
        return ApiResponse.onSuccess(meService.get(UUID.fromString(authentication.getName()), authentication.getToken()));
    }
}
