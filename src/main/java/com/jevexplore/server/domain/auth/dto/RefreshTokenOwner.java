package com.jevexplore.server.domain.auth.dto;

import java.util.UUID;

/** refresh token 주인과, 처음 로그인 때 '로그인 상태 유지'를 골랐는지 (재발급해도 같은 쿠키 방식) */
public record RefreshTokenOwner(UUID userId, boolean remember) {
}
