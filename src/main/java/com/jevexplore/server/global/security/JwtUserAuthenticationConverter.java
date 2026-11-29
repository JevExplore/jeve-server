package com.jevexplore.server.global.security;

import com.jevexplore.server.global.security.TokenUserLookup.ActiveTokenUser;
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
    private final AccessTokenVersionPolicy versionPolicy;

    public JwtUserAuthenticationConverter(TokenUserLookup tokenUserLookup, AccessTokenVersionPolicy versionPolicy) {
        this.tokenUserLookup = tokenUserLookup;
        this.versionPolicy = versionPolicy;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UUID userId = parseUserId(jwt.getSubject());
        // InvalidBearerTokenException → BearerTokenAuthenticationFilter가 401로 응답
        ActiveTokenUser user = tokenUserLookup.findActiveUser(userId)
                .filter(found -> versionPolicy.matches(jwt, found.refreshVersion()))
                .orElseThrow(() -> new InvalidBearerTokenException("사용할 수 없는 계정입니다."));
        return new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_" + user.role())), userId.toString());
    }

    private UUID parseUserId(String subject) {
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidBearerTokenException("잘못된 토큰입니다.");
        }
    }
}
