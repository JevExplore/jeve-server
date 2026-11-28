package com.jevexplore.server.domain.auth.dto;

import java.util.UUID;

/**
 * refresh token 주인과, 처음 로그인 때 '로그인 상태 유지'를 골랐는지 (재발급해도 같은 쿠키 방식).
 * refreshVersion: 발급 때 계정의 refresh_version. 재발급해도 그대로 이어감. 버전이 저장 안 된 예전 토큰은 0
 */
public record RefreshTokenOwner(UUID userId, boolean remember, long refreshVersion) {
}
