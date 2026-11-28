package com.jevexplore.server.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 비밀번호 초기화. 12자 이상, 72바이트 이하 */
public record AdminUserPasswordRequest(@NotBlank @Size(min = 12, max = 100) String password) {

    @Override
    public String toString() {
        return "AdminUserPasswordRequest[password=****]";
    }
}
