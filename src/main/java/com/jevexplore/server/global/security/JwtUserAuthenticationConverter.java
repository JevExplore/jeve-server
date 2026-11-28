package com.jevexplore.server.global.security;

import com.jevexplore.server.global.security.TokenUserLookup.ActiveTokenUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 서명·만료가 맞는 토큰이라도 요청마다 계정을 다시 확인함.
 * 비활성화, 역할 변경, 비밀번호 초기화가 토큰 만료(기본 1시간)를 기다리지 않고 바로 반영되게 하려고.
 * 권한은 토큰의 role 클레임이 아니라 DB의 현재 역할로 줌
 */
@Component
public class JwtUserAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final TokenUserLookup tokenUserLookup;
    private final boolean versionCheckEnabled;

    public JwtUserAuthenticationConverter(TokenUserLookup tokenUserLookup,
                                          @Value("${app.auth.access-version-check-enabled:true}") boolean versionCheckEnabled) {
        this.tokenUserLookup = tokenUserLookup;
        this.versionCheckEnabled = versionCheckEnabled;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UUID userId = parseUserId(jwt.getSubject());
        // InvalidBearerTokenException → BearerTokenAuthenticationFilter가 401로 응답
        ActiveTokenUser user = tokenUserLookup.findActiveUser(userId)
                .filter(found -> !versionCheckEnabled || found.refreshVersion() == tokenVersion(jwt))
                .orElseThrow(() -> new InvalidBearerTokenException("사용할 수 없는 계정입니다."));
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + user.role())), userId.toString());
    }

    /**
     * 발급 때의 refresh_version. 막기·비밀번호 초기화로 DB 버전이 오르면 그 전 토큰은 다시 열어도 안 통함.
     * ver가 없는 예전 토큰(#76 전 발급)은 0으로 봄. 버전이 한 번도 안 오른 계정만 만료까지 통과
     */
    private long tokenVersion(Jwt jwt) {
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

    private UUID parseUserId(String subject) {
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidBearerTokenException("잘못된 토큰입니다.");
        }
    }
}
