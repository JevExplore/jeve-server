package com.jevexplore.server.domain.auth.controller;

import com.jayway.jsonpath.JsonPath;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.auth.service.AdminUserService;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import com.jevexplore.server.global.security.JwtProvider;
import jakarta.servlet.http.Cookie;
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
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 계정 관리 API (#47). Redis(docker compose)가 떠 있어야 돌아감 */
@SpringBootTest(properties = {"app.auth.refresh-version-enabled=true", "app.admin.account-management-enabled=true",
        "app.auth.access-version-check-enabled=true"})
@AutoConfigureMockMvc
@Transactional
class AdminUserControllerTest {

    private static final String API = "/api/v1/admin/users";
    private static final String ADMIN_LOGIN_ID = "acct-test-admin";
    private static final String USER_LOGIN_ID = "acct-test-user";
    private static final String PASSWORD = "test-password-12";
    private static final String COOKIE = RefreshTokenCookie.NAME;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private JwtEncoder jwtEncoder;

    private AppUser admin;
    private AppUser user;

    @BeforeEach
    void setUp() {
        redisTemplate.delete(redisTemplate.keys("auth:login-attempt:*"));
        String hash = passwordEncoder.encode(PASSWORD);
        admin = appUserRepository.save(AppUser.create(ADMIN_LOGIN_ID, hash, "계정 관리 테스트", UserRole.ADMIN));
        user = appUserRepository.save(AppUser.create(USER_LOGIN_ID, hash, "계정 관리 대상", UserRole.USER));
    }

    @Test
    void USER_토큰이면_403() throws Exception {
        mockMvc.perform(get(API).header("Authorization", bearer(USER_LOGIN_ID, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH4004"));
    }

    @Test
    void 목록에_막힌_계정까지_보인다() throws Exception {
        user.deactivate();
        mockMvc.perform(get(API).header("Authorization", bearer(ADMIN_LOGIN_ID, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.users[?(@.loginId == 'acct-test-user')].active").value(false))
                .andExpect(jsonPath("$.result.users[0].userId").exists());
    }

    @Test
    void 만든_계정으로_로그인되고_같은_아이디는_409() throws Exception {
        String body = """
                {"loginId": "acct-new.user", "password": "new-password-12", "displayName": "새 팀원", "role": "USER"}
                """;
        send(post(API), body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.loginId").value("acct-new.user"))
                .andExpect(jsonPath("$.result.role").value("USER"))
                .andExpect(jsonPath("$.result.active").value(true))
                .andExpect(jsonPath("$.result.password").doesNotExist());
        login("acct-new.user", "new-password-12").andExpect(status().isOk());

        send(post(API), body)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT4091"));
    }

    @Test
    void 아이디_형식이나_비밀번호_길이가_틀리면_400() throws Exception {
        String template = """
                {"loginId": "%s", "password": "%s", "displayName": "팀원", "role": "USER"}
                """;
        send(post(API), template.formatted("한글아이디", "new-password-12")).andExpect(status().isBadRequest());
        send(post(API), template.formatted("ab", "new-password-12")).andExpect(status().isBadRequest());
        send(post(API), template.formatted("acct-short", "short-pw")).andExpect(status().isBadRequest());
        // 25자지만 75바이트 (BCrypt 72바이트 초과)
        send(post(API), template.formatted("acct-long", "가".repeat(25))).andExpect(status().isBadRequest());
        send(post(API), """
                {"loginId": "acct-norole", "password": "new-password-12", "displayName": "팀원"}
                """).andExpect(status().isBadRequest());
    }

    @Test
    void 막으면_access_token과_refresh_token이_바로_막히고_다시_열면_로그인된다() throws Exception {
        String accessToken = bearer(USER_LOGIN_ID, PASSWORD);
        // refresh는 Redis 폐기(커밋 뒤)가 아니라 재발급 때 DB 활성 여부로 막힘
        String refreshToken = login(USER_LOGIN_ID, PASSWORD).andReturn().getResponse().getCookie(COOKIE).getValue();

        send(patch(API + "/" + user.getUserId() + "/active"), "{\"active\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.active").value(false));

        mockMvc.perform(get("/api/v1/anything").header("Authorization", accessToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, refreshToken)))
                .andExpect(status().isUnauthorized());
        login(USER_LOGIN_ID, PASSWORD).andExpect(status().isUnauthorized());

        send(patch(API + "/" + user.getUserId() + "/active"), "{\"active\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.active").value(true));
        login(USER_LOGIN_ID, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void 자기_계정은_못_막고_없는_계정은_404() throws Exception {
        send(patch(API + "/" + admin.getUserId() + "/active"), "{\"active\": false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ACCOUNT4001"));
        send(patch(API + "/" + UUID.randomUUID() + "/active"), "{\"active\": false}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT4041"));
    }

    @Test
    void 마지막_활성_관리자는_못_막는다() {
        // 두 관리자가 서로를 동시에 막는 경우: 먼저 처리된 쪽 뒤에는 활성 ADMIN이 1명만 남음
        appUserRepository.findAll().stream()
                .filter(u -> u.getUserRole() == UserRole.ADMIN && !u.getUserId().equals(admin.getUserId()))
                .forEach(AppUser::deactivate);
        appUserRepository.flush();

        assertThatThrownBy(() -> adminUserService.changeActive(UUID.randomUUID(), admin.getUserId(), false))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorStatus()).isEqualTo(ErrorStatus.ACCOUNT_LAST_ADMIN));
        assertThat(appUserRepository.findById(admin.getUserId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void 비밀번호를_초기화하면_예전_비밀번호가_막힌다() throws Exception {
        // refresh token 폐기는 커밋 뒤에 해서 롤백되는 이 테스트에서는 안 돎. AdminUserConcurrencyTest에서 확인
        send(put(API + "/" + user.getUserId() + "/password"), "{\"password\": \"reset-password-12\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").doesNotExist());

        login(USER_LOGIN_ID, PASSWORD).andExpect(status().isUnauthorized());
        login(USER_LOGIN_ID, "reset-password-12").andExpect(status().isOk());
    }

    @Test
    void 비밀번호를_초기화하면_그_전_access_token이_바로_막힌다() throws Exception {
        String accessToken = bearer(USER_LOGIN_ID, PASSWORD);
        expectAuthenticatedUser(accessToken);

        send(put(API + "/" + user.getUserId() + "/password"), "{\"password\": \"reset-password-12\"}")
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/anything").header("Authorization", accessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH4003"));
        expectAuthenticatedUser(bearer(USER_LOGIN_ID, "reset-password-12"));
    }

    @Test
    void 버전이_오른_계정도_새로_로그인해서_재발급한_access_token은_통한다() throws Exception {
        send(put(API + "/" + user.getUserId() + "/password"), "{\"password\": \"reset-password-12\"}")
                .andExpect(status().isOk());

        Cookie refreshCookie = login(USER_LOGIN_ID, "reset-password-12")
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie(COOKIE);
        String body = mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // 재발급 경로가 ver를 빼거나 0을 넣으면 여기서 401
        expectAuthenticatedUser("Bearer " + JsonPath.read(body, "$.result.accessToken"));
    }

    @Test
    void 막았다가_다시_열어도_막기_전_access_token은_안_통한다() throws Exception {
        String beforeBlock = bearer(USER_LOGIN_ID, PASSWORD);

        send(patch(API + "/" + user.getUserId() + "/active"), "{\"active\": false}").andExpect(status().isOk());
        send(patch(API + "/" + user.getUserId() + "/active"), "{\"active\": true}").andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/anything").header("Authorization", beforeBlock))
                .andExpect(status().isUnauthorized());
        expectAuthenticatedUser(bearer(USER_LOGIN_ID, PASSWORD));
    }

    @Test
    void ver_없는_예전_토큰은_버전이_안_오른_계정만_통한다() throws Exception {
        String legacy = "Bearer " + tokenWithoutVersion(user.getUserId());
        expectAuthenticatedUser(legacy);

        send(put(API + "/" + user.getUserId() + "/password"), "{\"password\": \"reset-password-12\"}")
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/anything").header("Authorization", legacy))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 요청_toString에_비밀번호가_안_찍힌다() {
        String text = new com.jevexplore.server.domain.auth.dto.AdminUserCreateRequest(
                "acct-x", "secret-password-1", "이름", UserRole.USER).toString();
        assertThat(text).doesNotContain("secret-password-1").contains("acct-x");
        assertThat(new com.jevexplore.server.domain.auth.dto.AdminUserPasswordRequest("secret-password-1").toString())
                .doesNotContain("secret-password-1");
    }

    // ---- helpers ----

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mockMvc.perform(request
                .header("Authorization", bearer(ADMIN_LOGIN_ID, PASSWORD))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions login(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"loginId\": \"%s\", \"password\": \"%s\"}".formatted(loginId, password)));
    }

    /**
     * USER 토큰이 인증은 통과하고 권한 검사에서 막히는지 (403 AUTH4004). 401이 아닌 것만 보면
     * 접근 제어가 빠져서 익명에게 404를 줘도 통과해 버려서 구체적으로 봄
     */
    private void expectAuthenticatedUser(String authorization) throws Exception {
        mockMvc.perform(get(API).header("Authorization", authorization))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH4004"));
    }

    /** #76 전에 발급된 형태 (ver 클레임 없음) */
    private String tokenWithoutVersion(UUID userId) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtProvider.ISSUER)
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim(JwtProvider.ROLE_CLAIM, "USER")
                .build();
        return jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private String bearer(String loginId, String password) throws Exception {
        String body = login(loginId, password).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(body, "$.result.accessToken");
    }
}
