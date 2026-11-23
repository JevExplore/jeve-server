package com.jevexplore.server.global.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, Duration accessTokenValidity) {

    public JwtProperties {
        // HS256은 32바이트 미만 키로 서명하면 실패하니 뜰 때 바로 막음
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET은 32바이트 이상이어야 합니다.");
        }
        // 0이나 음수면 발급 즉시 만료된 토큰이 나가니 설정 실수를 뜰 때 잡음
        if (accessTokenValidity == null || accessTokenValidity.isZero() || accessTokenValidity.isNegative()) {
            throw new IllegalStateException("JWT_ACCESS_TOKEN_VALIDITY는 0보다 커야 합니다.");
        }
    }
}
