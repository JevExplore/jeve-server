package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** app.auth.session-refresh-cookie가 꺼져 있으면(첫 배포) remember=false여도 예전처럼 14일 쿠키, 세션 키도 안 씀 */
@SpringBootTest(properties = "app.auth.session-refresh-cookie=false")
@AutoConfigureMockMvc
@Transactional
class AuthSessionCookieDisabledTest {

    private static final String LOGIN_ID = "session-off-test-user";
    private static final String PASSWORD = "test-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @BeforeEach
    void setUp() {
        redisTemplate.delete(redisTemplate.keys("auth:login-attempt:*"));
        appUserRepository.save(
                AppUser.create(LOGIN_ID, passwordEncoder.encode(PASSWORD), "세션 쿠키 꺼짐 테스트", UserRole.USER));
    }

    @Test
    void 꺼져_있으면_상태_유지를_안_해도_14일_쿠키다() throws Exception {
        jakarta.servlet.http.Cookie cookie = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"loginId": "%s", "password": "%s", "remember": false}
                                """.formatted(LOGIN_ID, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(RefreshTokenCookie.NAME);
        assertThat(cookie.getMaxAge()).isEqualTo(14 * 24 * 60 * 60);
        // 토큰도 예전 키에 저장 (예전 버전이 읽고 폐기할 수 있게)
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(cookie.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(redisTemplate.hasKey("auth:refresh:" + hash)).isTrue();
        assertThat(redisTemplate.hasKey("auth:refresh-session:" + hash)).isFalse();
    }
}
