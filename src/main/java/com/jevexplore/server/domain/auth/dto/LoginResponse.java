package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.jevexplore.server.domain.auth.entity.UserRole;

/** expiresIn: access token 남은 시간(초) */
public record LoginResponse(
        @Schema(description = "Authorization: Bearer 에 넣는 access token. refresh token은 body가 아니라 HttpOnly 쿠키로 옴")
        String accessToken,
        @Schema(description = "access token 남은 시간(초)", example = "3600")
        long expiresIn,
        @Schema(description = "USER와 ADMIN 모두 검색·내 정보 조회 가능. /api/v1/admin/**(검토·계정·마스터 관리)는 ADMIN만", example = "USER")
        UserRole role,
        @Schema(description = "화면에 보일 이름", example = "홍길동")
        String displayName
) {
}
