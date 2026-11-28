package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.dto.AdminUserActiveRequest;
import com.jevexplore.server.domain.auth.dto.AdminUserCreateRequest;
import com.jevexplore.server.domain.auth.dto.AdminUserListResponse;
import com.jevexplore.server.domain.auth.dto.AdminUserPasswordRequest;
import com.jevexplore.server.domain.auth.dto.AdminUserResponse;
import com.jevexplore.server.domain.auth.service.AdminUserService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * /api/v1/admin/** 이라 ADMIN만 (SecurityConfig).
 * app.admin.account-management-enabled가 true일 때만 뜸 (기본 true, 꺼져 있으면 404). app.auth.refresh-version-enabled가
 * 전체 Pod에서 켜진 다음 배포에서 켬. 먼저 켜면 롤링 배포 중 예전 설정의 Pod가 초기화 전 토큰으로 재발급하거나
 * 초기화 뒤 새 세션까지 지울 수 있음
 */
@ConditionalOnProperty(name = "app.admin.account-management-enabled", havingValue = "true")
@Tag(name = "계정 관리", description = "ADMIN이 팀원 계정을 만들고 막고 비밀번호를 초기화함")
@RestController
@RequestMapping("/api/v1/admin/users")
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService adminUserService;

    @Operation(summary = "계정 목록", description = "만든 순서대로. 막힌 계정도 같이 보임")
    @GetMapping
    public ApiResponse<AdminUserListResponse> list() {
        return ApiResponse.onSuccess(adminUserService.list());
    }

    @Operation(summary = "계정 만들기",
            description = "아이디는 영문, 숫자, '.', '_', '-' 3~50자. 초기 비밀번호 12자 이상, 72바이트 이하. "
                    + "실패: 400 COMMON400(입력값), 409 ACCOUNT4091(아이디 중복)")
    @PostMapping
    public ApiResponse<AdminUserResponse> create(@Valid @RequestBody AdminUserCreateRequest request,
                                                 Authentication authentication) {
        return ApiResponse.onSuccess(adminUserService.create(actorId(authentication), request));
    }

    @Operation(summary = "계정 막기, 다시 열기",
            description = "막으면 그 전에 나간 refresh token은 재발급 안 되고 쓰던 access token도 바로 401. "
                    + "실패: 400 ACCOUNT4001(자기 계정), 404 ACCOUNT4041, 409 ACCOUNT4092(마지막 활성 관리자)")
    @PatchMapping("/{userId}/active")
    public ApiResponse<AdminUserResponse> changeActive(@PathVariable UUID userId,
                                                       @Valid @RequestBody AdminUserActiveRequest request,
                                                       Authentication authentication) {
        return ApiResponse.onSuccess(adminUserService.changeActive(actorId(authentication), userId, request.active()));
    }

    @Operation(summary = "비밀번호 초기화",
            description = "12자 이상, 72바이트 이하. 그 전에 나간 refresh token은 재발급 안 됨(다른 곳 로그인도 끊김). result는 null. "
                    + "실패: 400 COMMON400, 404 ACCOUNT4041")
    @PutMapping("/{userId}/password")
    public ApiResponse<Void> resetPassword(@PathVariable UUID userId,
                                           @Valid @RequestBody AdminUserPasswordRequest request,
                                           Authentication authentication) {
        adminUserService.resetPassword(actorId(authentication), userId, request.password());
        return ApiResponse.onSuccess(null);
    }

    /** JwtUserAuthenticationConverter가 name에 userId를 넣어 둠 */
    private UUID actorId(Authentication authentication) {
        return UUID.fromString(authentication.getName());
    }
}
