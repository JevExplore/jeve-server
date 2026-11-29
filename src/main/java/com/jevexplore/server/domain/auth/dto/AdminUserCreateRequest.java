package com.jevexplore.server.domain.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.jevexplore.server.domain.auth.entity.UserRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 관리자가 만드는 계정. 아이디는 영문, 숫자, '.', '_', '-' 3~50자.
 * 초기 비밀번호는 12자 이상 (초기 관리자와 같은 기준). 72바이트 제한은 서비스에서 봄
 */
public record AdminUserCreateRequest(
        @Schema(description = "영문, 숫자, . _ - 3~50자. 이미 있으면 409", example = "hong.gd")
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9._-]{3,50}$") String loginId,
        @Schema(description = "초기 비밀번호 직접 입력 (예시 값 없음, Try it out에서 지우고 입력). 12자 이상, UTF-8 72바이트 이하", format = "password")
        @NotBlank @Size(min = 12, max = 100) String password,
        @Schema(description = "화면에 보일 이름", example = "홍길동")
        @NotBlank @Size(max = 100) String displayName,
        @Schema(description = "USER 또는 ADMIN", example = "USER")
        @NotNull UserRole role
) {

    @Override
    public String toString() {
        return "AdminUserCreateRequest[loginId=" + loginId + ", password=****, displayName=" + displayName
                + ", role=" + role + "]";
    }
}
