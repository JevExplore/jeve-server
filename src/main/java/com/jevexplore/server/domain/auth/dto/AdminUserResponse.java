package com.jevexplore.server.domain.auth.dto;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;

import java.time.Instant;
import java.util.UUID;

public record AdminUserResponse(
        UUID userId,
        String loginId,
        String displayName,
        UserRole role,
        boolean active,
        Instant createdAt
) {

    public static AdminUserResponse from(AppUser user) {
        return new AdminUserResponse(user.getUserId(), user.getLoginId(), user.getDisplayName(), user.getUserRole(),
                user.isActive(), user.getCreatedAt());
    }
}
