package com.jevexplore.server.global.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * access token의 ver(발급 때 refresh_version)와 DB 버전 비교 (#76). 토큰 검증(JwtUserAuthenticationConverter)과
 * 요청 중에 계정을 다시 읽는 곳(내 정보 등)이 같은 규칙을 씀
 */
@Component
public class AccessTokenVersionPolicy {

    private final boolean enabled;

    public AccessTokenVersionPolicy(@Value("${app.auth.access-version-check-enabled:true}") boolean enabled) {
        this.enabled = enabled;
    }

    /** 검사를 끈 환경(롤링 배포 1단계)이면 늘 true */
    public boolean matches(Jwt jwt, long currentVersion) {
        return !enabled || tokenVersion(jwt) == currentVersion;
    }

    /**
     * 발급 때의 refresh_version. 막기·비밀번호 초기화로 DB 버전이 오르면 그 전 토큰은 다시 열어도 안 통함.
     * ver가 없는 예전 토큰(#76 전 발급)은 0으로 봄. 버전이 한 번도 안 오른 계정만 만료까지 통과
     */
    private static long tokenVersion(Jwt jwt) {
        if (!jwt.hasClaim(JwtProvider.VERSION_CLAIM)) {
            return 0L;
        }
        // 정수만. 1.5처럼 소수부가 있는 값을 longValue()로 잘라서 1과 같게 보지 않음 (발급기는 long만 넣음)
        Object ver = jwt.getClaims().get(JwtProvider.VERSION_CLAIM);
        if (ver instanceof Integer version && version >= 0) {
            return version.longValue();
        }
        if (ver instanceof Long version && version >= 0L) {
            return version;
        }
        throw new InvalidBearerTokenException("잘못된 토큰입니다.");
    }
}
