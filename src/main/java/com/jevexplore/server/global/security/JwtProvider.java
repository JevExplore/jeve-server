package com.jevexplore.server.global.security;

import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JwtProvider {

    public static final String ISSUER = "jeve-server";
    public static final String ROLE_CLAIM = "role";
    /** 발급 때 계정의 refresh_version. 막기, 비밀번호 초기화로 버전이 오르면 이 토큰도 바로 막힘 (#76) */
    public static final String VERSION_CLAIM = "ver";

    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;

    /**
     * role: USER / ADMIN. ROLE_ 접두어 없이 넘김 (SecurityConfig에서 붙임).
     * refreshVersion: 로그인은 비밀번호를 확인한 계정 행의 값, 재발급은 쓴 refresh token의 값
     */
    public String createAccessToken(UUID userId, String role, long refreshVersion) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(jwtProperties.accessTokenValidity()))
                .claim(ROLE_CLAIM, role)
                .claim(VERSION_CLAIM, refreshVersion)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long accessTokenValiditySeconds() {
        return jwtProperties.accessTokenValidity().toSeconds();
    }
}
