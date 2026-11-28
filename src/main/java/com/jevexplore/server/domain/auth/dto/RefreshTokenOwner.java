package com.jevexplore.server.domain.auth.dto;

import java.util.UUID;

/**
 * refresh token 주인과, 처음 로그인 때 '로그인 상태 유지'를 골랐는지 (재발급해도 같은 쿠키 방식).
 * authTime: 이 토큰 줄기가 시작된 로그인 시각(epoch ms). 재발급해도 그대로 이어감. 모르면 0 (#47 전에 만든 토큰)
 */
public record RefreshTokenOwner(UUID userId, boolean remember, long authTime) {
}
