package com.jevexplore.server.global.security;

import java.util.Optional;
import java.util.UUID;

/**
 * 토큰의 사용자(sub)가 지금도 쓸 수 있는 계정인지, 현재 역할이 뭔지 확인.
 * 구현은 auth 도메인에 둠 (global이 domain을 직접 참조하지 않게)
 */
public interface TokenUserLookup {

    /** 활성 계정이면 현재 역할(USER / ADMIN), 없거나 비활성이면 empty */
    Optional<String> findActiveUserRole(UUID userId);
}
