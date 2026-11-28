package com.jevexplore.server.domain.auth.dto;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** 지금 로그인한 사람. 칸 이름은 계정 관리 응답(AdminUserResponse)과 같게 */
@Schema(description = "지금 로그인한 사람")
public record MeResponse(
        @Schema(description = "계정 ID", example = "3f2b8c1e-7a4d-4e9b-9c2a-1d5e6f7a8b9c")
        UUID userId,
        @Schema(description = "로그인 아이디", example = "kim.jisu")
        String loginId,
        @Schema(description = "화면에 보일 이름", example = "김지수")
        String displayName,
        @Schema(description = "USER = 인재 검색, ADMIN = 정규화 검토·관리", example = "ADMIN")
        UserRole role
) {

    public static MeResponse from(AppUser user) {
        return new MeResponse(user.getUserId(), user.getLoginId(), user.getDisplayName(), user.getUserRole());
    }
}
