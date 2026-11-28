package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthControllerTest {

    private static final String ADMIN_LOGIN_ID = "auth-test-admin";
    private static final String USER_LOGIN_ID = "auth-test-user";
    private static final String INACTIVE_LOGIN_ID = "auth-test-inactive";
    private static final String PASSWORD = "test-password";
    /** 아직 admin API가 없어서 Security를 통과하면 404 */
    private static final String ADMIN_API = "/api/v1/admin/anything";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private AppUser user;

    @BeforeEach
    void setUp() {
        // 로그인 시도 횟수는 Redis에 남아서 테스트끼리, 실행끼리 쌓임
        redisTemplate.delete(redisTemplate.keys("auth:login-attempt:*"));
        String hash = passwordEncoder.encode(PASSWORD);
        appUserRepository.save(AppUser.create(ADMIN_LOGIN_ID, hash, "인증 테스트", UserRole.ADMIN));
        user = appUserRepository.save(AppUser.create(USER_LOGIN_ID, hash, "인증 테스트 사용자", UserRole.USER));

        AppUser inactive = AppUser.create(INACTIVE_LOGIN_ID, hash, "비활성 계정", UserRole.USER);
        inactive.deactivate();
        appUserRepository.save(inactive);
    }

    // ---- 로그인 ----

    @Test
    void 로그인_성공하면_role이_담긴_토큰을_준다() throws Exception {
        String token = JsonPath.read(login(ADMIN_LOGIN_ID, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.code").value("COMMON200"))
                .andExpect(jsonPath("$.result.role").value("ADMIN"))
                .andExpect(jsonPath("$.result.displayName").value("인증 테스트"))
                .andExpect(jsonPath("$.result.expiresIn").value(3600))
                .andReturn().getResponse().getContentAsString(), "$.result.accessToken");

        Jwt jwt = jwtDecoder.decode(token);
        assertThat(jwt.getClaimAsString("role")).isEqualTo("ADMIN");
        assertThat(jwt.getSubject()).isNotBlank();
    }

    @Test
    void local_시드_계정으로_로그인된다() throws Exception {
        login("user", "jeve1234!").andExpect(status().isOk()).andExpect(jsonPath("$.result.role").value("USER"));
        login("admin", "jeve1234!").andExpect(status().isOk()).andExpect(jsonPath("$.result.role").value("ADMIN"));
    }

    @Test
    void 비밀번호가_틀리면_401() throws Exception {
        expectLoginFailed(login(ADMIN_LOGIN_ID, "wrong-password"));
    }

    @Test
    void 없는_아이디면_401() throws Exception {
        expectLoginFailed(login("no-such-user", PASSWORD));
    }

    @Test
    void 비활성_계정이면_비밀번호가_맞아도_401() throws Exception {
        expectLoginFailed(login(INACTIVE_LOGIN_ID, PASSWORD));
    }

    @Test
    void 비밀번호가_72바이트를_넘으면_500이_아니라_401() throws Exception {
        login(ADMIN_LOGIN_ID, "a".repeat(73)).andExpect(status().isUnauthorized());
        // 한글 30자 = 90바이트. 글자 수(@Size)로는 안 걸리는 경우
        login(ADMIN_LOGIN_ID, "가".repeat(30)).andExpect(status().isUnauthorized());
    }

    @Test
    void 입력이_비었거나_100자를_넘으면_400() throws Exception {
        login("", PASSWORD).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON400"));
        login(ADMIN_LOGIN_ID, "a".repeat(101)).andExpect(status().isBadRequest());
    }

    @Test
    void 로그인_요청에_잘못된_토큰이_붙어_있어도_로그인된다() throws Exception {
        mockMvc.perform(post("/api/v1/auth/login")
                        .header("Authorization", "Bearer expired-or-broken-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(ADMIN_LOGIN_ID, PASSWORD)))
                .andExpect(status().isOk());
    }

    // ---- 토큰 검증 ----

    @Test
    void 토큰_없이_보호된_API를_부르면_401() throws Exception {
        expectUnauthenticated(mockMvc.perform(get("/api/v1/anything")));
    }

    @Test
    void 서명이_다른_토큰은_401() throws Exception {
        SecretKeySpec otherKey = new SecretKeySpec(
                "another-secret-key-at-least-32-bytes!!".getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        String forged = encode(new NimbusJwtEncoder(new ImmutableSecret<>(otherKey)), Instant.now().plusSeconds(600));

        expectUnauthenticated(callAdminApi(forged));
    }

    @Test
    void 만료된_토큰은_401() throws Exception {
        // 기본 검증기가 60초 시계 오차를 허용해서 그보다 넉넉히 과거로
        String expired = encode(jwtEncoder, Instant.now().minus(Duration.ofMinutes(5)));

        expectUnauthenticated(callAdminApi(expired));
    }

    // ---- 권한 ----

    @Test
    void USER_토큰으로_admin_API를_부르면_403() throws Exception {
        callAdminApi(loginAndGetToken(USER_LOGIN_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value("AUTH4004"));
    }

    @Test
    void ADMIN_토큰이면_admin_API_권한_검사를_통과한다() throws Exception {
        callAdminApi(loginAndGetToken(ADMIN_LOGIN_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON404"));
    }

    @Test
    void 지원하지_않는_메서드면_405() throws Exception {
        mockMvc.perform(get("/api/v1/auth/login").header("Authorization", "Bearer " + loginAndGetToken(ADMIN_LOGIN_ID)))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("COMMON405"));
    }

    @Test
    void 토큰_발급_뒤에_비활성화되면_그_토큰은_바로_401() throws Exception {
        String token = loginAndGetToken(USER_LOGIN_ID);
        user.deactivate();
        appUserRepository.flush();

        expectUnauthenticated(mockMvc.perform(get("/api/v1/anything").header("Authorization", "Bearer " + token)));
    }

    @Test
    void 토큰_발급_뒤에_역할이_바뀌면_DB의_현재_역할로_권한을_준다() throws Exception {
        String token = loginAndGetToken(USER_LOGIN_ID);   // 토큰의 role 클레임은 USER
        user.changeRole(UserRole.ADMIN);
        appUserRepository.flush();

        callAdminApi(token).andExpect(status().isNotFound());
    }

    @Test
    void 로그인_요청_toString에_비밀번호가_안_찍힌다() {
        String text = new com.jevexplore.server.domain.auth.dto.LoginRequest("admin", "secret-pw", true).toString();
        assertThat(text).doesNotContain("secret-pw").contains("admin");
    }

    // ---- helpers ----

    /** 아이디 없음 / 비밀번호 틀림 / 비활성 모두 같은 응답 */
    private void expectLoginFailed(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value("AUTH4001"))
                .andExpect(jsonPath("$.message").value("아이디 또는 비밀번호가 올바르지 않습니다."))
                .andExpect(jsonPath("$.result").value(nullValue()));
    }

    /** 토큰 없음 / 서명 오류 / 만료 / 비활성 계정은 Security에서 같은 401 */
    private void expectUnauthenticated(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value("AUTH4003"))
                .andExpect(jsonPath("$.result").value(nullValue()));
    }

    private ResultActions login(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(loginId, password)));
    }

    private String loginAndGetToken(String loginId) throws Exception {
        String body = login(loginId, PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.result.accessToken");
    }

    private ResultActions callAdminApi(String token) throws Exception {
        return mockMvc.perform(get(ADMIN_API).header("Authorization", "Bearer " + token));
    }

    /** ADMIN 계정 sub로 직접 서명한 토큰 */
    private String encode(JwtEncoder encoder, Instant expiresAt) {
        AppUser admin = appUserRepository.findByLoginId(ADMIN_LOGIN_ID).orElseThrow();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("jeve-server")
                .subject(admin.getUserId().toString())
                .issuedAt(expiresAt.minus(Duration.ofHours(1)))
                .expiresAt(expiresAt)
                .claim("role", "ADMIN")
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private String loginBody(String loginId, String password) {
        return """
                {"loginId": "%s", "password": "%s"}
                """.formatted(loginId, password);
    }
}
