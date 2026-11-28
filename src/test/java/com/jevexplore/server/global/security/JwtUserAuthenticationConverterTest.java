package com.jevexplore.server.global.security;

import com.jevexplore.server.global.security.TokenUserLookup.ActiveTokenUser;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** ver 클레임 형식 (#76). DB 없이 Converter만 */
class JwtUserAuthenticationConverterTest {

    private final UUID userId = UUID.randomUUID();
    private final JwtUserAuthenticationConverter converter =
            new JwtUserAuthenticationConverter(id -> Optional.of(new ActiveTokenUser("USER", 1L)),
                    new AccessTokenVersionPolicy(true));

    @Test
    void 정수_ver가_DB_버전과_같으면_통과() {
        assertThat(converter.convert(jwt(1L))).isNotNull();
        assertThat(converter.convert(jwt(1))).isNotNull();
    }

    @Test
    void 소수_문자열_음수_ver는_거절() {
        assertThatThrownBy(() -> converter.convert(jwt(1.5))).isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> converter.convert(jwt("1"))).isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> converter.convert(jwt(-1L))).isInstanceOf(InvalidBearerTokenException.class);
    }

    private Jwt jwt(Object ver) {
        return Jwt.withTokenValue("t")
                .header("alg", "HS256")
                .subject(userId.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .claim(JwtProvider.VERSION_CLAIM, ver)
                .build();
    }
}
