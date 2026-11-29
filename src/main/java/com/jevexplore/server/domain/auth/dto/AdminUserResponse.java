package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;

import java.time.Instant;
import java.util.UUID;

public record AdminUserResponse(
        @Schema(description = "계정 ID", example = "3f2b8c1e-6a4d-4e8b-9c1a-2d5e7f9a0b13")
        UUID userId,
        @Schema(description = "로그인 아이디", example = "hong.gd")
        String loginId,
        @Schema(description = "화면에 보일 이름", example = "홍길동")
        String displayName,
        @Schema(description = "USER 또는 ADMIN", example = "USER")
        UserRole role,
        @Schema(description = "false면 막힌 계정 (지우지 않음)", example = "true")
        boolean active,
        @Schema(description = "만든 시각 (UTC)", example = "2026-11-20T01:23:45Z")
        Instant createdAt
) {

    public static AdminUserResponse from(AppUser user) {
        return new AdminUserResponse(user.getUserId(), user.getLoginId(), user.getDisplayName(), user.getUserRole(),
                user.isActive(), user.getCreatedAt());
    }
}
