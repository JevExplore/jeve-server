package com.jevexplore.server.domain.auth.dto;

import com.jevexplore.server.domain.auth.entity.UserRole;

/** expiresIn: access token 남은 시간(초) */
public record LoginResponse(
        String accessToken,
        long expiresIn,
        UserRole role,
        String displayName
) {
}
