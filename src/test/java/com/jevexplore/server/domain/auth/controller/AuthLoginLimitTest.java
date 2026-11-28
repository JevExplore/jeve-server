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

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 로그인 시도 제한, '로그인 상태 유지'에 따른 refresh 쿠키 (#36). Redis(docker compose)가 떠 있어야 돌아감 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthLoginLimitTest {

    private static final String LOGIN_ID = "limit-test-user";
    private static final String PASSWORD = "test-password";
    private static final String COOKIE = RefreshTokenCookie.NAME;
    private static final String IP = "203.0.113.10";
    private static final String OTHER_IP = "203.0.113.20";
    private static final int FOURTEEN_DAYS = 14 * 24 * 60 * 60;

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
                AppUser.create(LOGIN_ID, passwordEncoder.encode(PASSWORD), "시도 제한 테스트", UserRole.USER));
    }

    // ---- 시도 제한 ----

    @Test
    void 다섯_번_틀리면_여섯_번째는_비밀번호가_맞아도_429() throws Exception {
        for (int i = 0; i < 5; i++) {
            login(LOGIN_ID, "wrong-password", IP).andExpect(status().isUnauthorized());
        }
        login(LOGIN_ID, PASSWORD, IP)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH4291"));
    }

    @Test
    void 막혀도_다른_IP에서는_로그인된다() throws Exception {
        for (int i = 0; i < 6; i++) {
            login(LOGIN_ID, "wrong-password", IP);
        }
        login(LOGIN_ID, PASSWORD, OTHER_IP).andExpect(status().isOk());
    }

    @Test
    void 막혀도_같은_IP의_다른_아이디는_로그인된다() throws Exception {
        appUserRepository.save(
                AppUser.create("limit-test-other", passwordEncoder.encode(PASSWORD), "다른 계정", UserRole.USER));
        for (int i = 0; i < 6; i++) {
            login(LOGIN_ID, "wrong-password", IP);
        }
        login("limit-test-other", PASSWORD, IP).andExpect(status().isOk());
    }

    @Test
    void 로그인에_성공하면_센_횟수가_지워진다() throws Exception {
        for (int i = 0; i < 4; i++) {
            login(LOGIN_ID, "wrong-password", IP).andExpect(status().isUnauthorized());
        }
        login(LOGIN_ID, PASSWORD, IP).andExpect(status().isOk());
        for (int i = 0; i < 5; i++) {
            login(LOGIN_ID, "wrong-password", IP).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void 없는_아이디도_똑같이_막힌다() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("limit-test-nobody", "wrong-password", IP).andExpect(status().isUnauthorized());
        }
        login("limit-test-nobody", "wrong-password", IP).andExpect(status().isTooManyRequests());
    }

    @Test
    void 시도_횟수_키에는_TTL이_있고_아이디_원문이_없다() throws Exception {
        login(LOGIN_ID, "wrong-password", IP);
        Set<String> keys = redisTemplate.keys("auth:login-attempt:*");
        assertThat(keys).hasSize(1);
        String key = keys.iterator().next();
        assertThat(key).doesNotContain(LOGIN_ID).doesNotContain(IP);
        assertThat(redisTemplate.getExpire(key)).isBetween(1L, 15 * 60L);
    }

    // ---- 로그인 상태 유지 ----

    @Test
    void 상태_유지를_안_하면_refresh_쿠키가_세션_쿠키다() throws Exception {
        MockHttpServletResponse response = login(LOGIN_ID, PASSWORD, IP, false)
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(response.getHeader("Set-Cookie")).doesNotContain("Max-Age").doesNotContain("Expires");
    }

    @Test
    void 상태_유지를_하거나_값을_안_보내면_14일_쿠키다() throws Exception {
        assertThat(login(LOGIN_ID, PASSWORD, IP, true).andReturn().getResponse().getCookie(COOKIE).getMaxAge())
                .isEqualTo(FOURTEEN_DAYS);
        assertThat(login(LOGIN_ID, PASSWORD, IP, null).andReturn().getResponse().getCookie(COOKIE).getMaxAge())
                .isEqualTo(FOURTEEN_DAYS);
    }

    @Test
    void 재발급해도_처음_고른_쿠키_방식을_이어간다() throws Exception {
        String sessionToken = login(LOGIN_ID, PASSWORD, IP, false).andReturn().getResponse()
                .getCookie(COOKIE).getValue();
        MockHttpServletResponse refreshed = refresh(sessionToken).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(refreshed.getHeader("Set-Cookie")).doesNotContain("Max-Age");
        // 한 번 더 바꿔도 그대로
        MockHttpServletResponse again = refresh(refreshed.getCookie(COOKIE).getValue())
                .andExpect(status().isOk()).andReturn().getResponse();
        assertThat(again.getHeader("Set-Cookie")).doesNotContain("Max-Age");

        String rememberToken = login(LOGIN_ID, PASSWORD, IP, true).andReturn().getResponse()
                .getCookie(COOKIE).getValue();
        assertThat(refresh(rememberToken).andReturn().getResponse().getCookie(COOKIE).getMaxAge())
                .isEqualTo(FOURTEEN_DAYS);
    }

    @Test
    void 이번_변경_전에_저장된_refresh_token은_상태_유지로_재발급된다() throws Exception {
        String token = login(LOGIN_ID, PASSWORD, IP, true).andReturn().getResponse().getCookie(COOKIE).getValue();
        // 예전 형식: 값이 userId만 (지금 상태 유지 토큰과 같은 모양이라 그대로 읽히는지)
        String key = redisTemplate.keys("auth:refresh:*").stream()
                .filter(k -> redisTemplate.opsForValue().get(k) != null)
                .filter(k -> !redisTemplate.opsForValue().get(k).contains(";"))
                .findFirst().orElseThrow();
        assertThat(redisTemplate.opsForValue().get(key)).matches("[0-9a-f-]{36}");
        assertThat(refresh(token).andReturn().getResponse().getCookie(COOKIE).getMaxAge()).isEqualTo(FOURTEEN_DAYS);
    }

    // ---- helpers ----

    private ResultActions login(String loginId, String password, String ip) throws Exception {
        return login(loginId, password, ip, null);
    }

    private ResultActions login(String loginId, String password, String ip, Boolean remember) throws Exception {
        String rememberField = remember == null ? "" : ", \"remember\": " + remember;
        return mockMvc.perform(post("/api/v1/auth/login")
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"%s\", \"password\": \"%s\"%s}".formatted(loginId, password, rememberField)));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, refreshToken)));
    }
}
