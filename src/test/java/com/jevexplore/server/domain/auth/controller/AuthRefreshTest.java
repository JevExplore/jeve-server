package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Redis(docker compose)가 떠 있어야 돌아감 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthRefreshTest {

    private static final String LOGIN_ID = "refresh-test-user";
    private static final String PASSWORD = "test-password";
    private static final String COOKIE = RefreshTokenCookie.NAME;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private AppUser user;

    @BeforeEach
    void setUp() {
        redisTemplate.delete(redisTemplate.keys("auth:login-attempt:*"));
        user = appUserRepository.save(
                AppUser.create(LOGIN_ID, passwordEncoder.encode(PASSWORD), "재발급 테스트", UserRole.USER));
    }

    @Test
    void 로그인하면_refresh_token을_HttpOnly_쿠키로_준다() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"loginId": "%s", "password": "%s"}
                                """.formatted(LOGIN_ID, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly(COOKIE, true))
                .andExpect(cookie().secure(COOKIE, true))
                .andExpect(cookie().sameSite(COOKIE, "Strict"))
                .andExpect(cookie().path(COOKIE, "/api/v1/auth"))
                .andExpect(cookie().maxAge(COOKIE, 14 * 24 * 60 * 60));
    }

    @Test
    void refresh_쿠키로_새_access_token과_새_refresh_token을_받는다() throws Exception {
        String refreshToken = loginAndGetRefreshToken();

        MockHttpServletResponse response = refresh(refreshToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.result.role").value("USER"))
                .andExpect(jsonPath("$.result.displayName").value("재발급 테스트"))
                .andReturn().getResponse();

        String newRefreshToken = response.getCookie(COOKIE).getValue();
        assertThat(newRefreshToken).isNotBlank().isNotEqualTo(refreshToken);
        refresh(newRefreshToken).andExpect(status().isOk());
    }

    @Test
    void refresh_쿠키가_없거나_모르는_값이면_401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH4002"));
        refresh("unknown-token").andExpect(status().isUnauthorized());
    }

    @Test
    void 교체_직후_같은_토큰이_다시_오면_401만_주고_새_토큰은_살려둔다() throws Exception {
        // 서버는 교체했는데 응답을 못 받은 프론트가 같은 토큰으로 다시 부른 경우
        String refreshToken = loginAndGetRefreshToken();
        String rotated = refresh(refreshToken).andReturn().getResponse().getCookie(COOKIE).getValue();

        refresh(refreshToken).andExpect(status().isUnauthorized());
        refresh(rotated).andExpect(status().isOk());
    }

    @Test
    void 유예시간이_지난_뒤_이미_쓴_토큰이_오면_그_계정_토큰이_전부_폐기된다() throws Exception {
        String stolen = loginAndGetRefreshToken();
        String rotated = refresh(stolen).andReturn().getResponse().getCookie(COOKIE).getValue();
        redisTemplate.delete("auth:refresh-grace:" + sha256(stolen));   // 10초 지난 상태로 만듦

        refresh(stolen).andExpect(status().isUnauthorized());
        // 정상 사용자 쪽 토큰도 같이 막힘. 다시 로그인해야 함
        refresh(rotated).andExpect(status().isUnauthorized());
    }

    @Test
    void 비활성화된_계정은_refresh_token이_있어도_401() throws Exception {
        String refreshToken = loginAndGetRefreshToken();
        user.deactivate();
        appUserRepository.flush();

        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void refresh_요청에_만료된_Bearer가_붙어_있어도_재발급된다() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Authorization", "Bearer expired-or-broken-token")
                        .cookie(new Cookie(COOKIE, loginAndGetRefreshToken())))
                .andExpect(status().isOk());
    }

    @Test
    void 로그아웃하면_refresh_token이_폐기되고_쿠키가_지워진다() throws Exception {
        String refreshToken = loginAndGetRefreshToken();

        mockMvc.perform(post("/api/v1/auth/logout").cookie(new Cookie(COOKIE, refreshToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.result").value(nullValue()))
                .andExpect(cookie().maxAge(COOKIE, 0))
                .andExpect(cookie().path(COOKIE, "/api/v1/auth"));

        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void 쿠키_없이_로그아웃해도_200() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout")).andExpect(status().isOk());
    }

    // ---- helpers ----

    private String loginAndGetRefreshToken() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"loginId": "%s", "password": "%s"}
                                """.formatted(LOGIN_ID, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        return response.getCookie(COOKIE).getValue();
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, refreshToken)));
    }

    private String sha256(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }
}
