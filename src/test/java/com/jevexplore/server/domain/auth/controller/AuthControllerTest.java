package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthControllerTest {

    private static final String LOGIN_ID = "auth-test-admin";
    private static final String USER_LOGIN_ID = "auth-test-user";
    private static final String INACTIVE_LOGIN_ID = "auth-test-inactive";
    private static final String PASSWORD = "test-password";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        String hash = passwordEncoder.encode(PASSWORD);
        appUserRepository.save(AppUser.create(LOGIN_ID, hash, "인증 테스트", UserRole.ADMIN));
        appUserRepository.save(AppUser.create(USER_LOGIN_ID, hash, "인증 테스트 사용자", UserRole.USER));

        AppUser inactive = AppUser.create(INACTIVE_LOGIN_ID, hash, "비활성 계정", UserRole.USER);
        inactive.deactivate();
        appUserRepository.save(inactive);
    }

    @Test
    void 로그인_성공하면_role이_담긴_토큰을_준다() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(LOGIN_ID, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.displayName").value("인증 테스트"))
                .andExpect(jsonPath("$.expiresIn").isNumber())
                .andReturn();

        String token = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        Jwt jwt = jwtDecoder.decode(token);
        assertThat(jwt.getClaimAsString("role")).isEqualTo("ADMIN");
        assertThat(jwt.getSubject()).isNotBlank();
    }

    @Test
    void 비밀번호가_틀리면_401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(LOGIN_ID, "wrong-password")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 없는_아이디면_401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("no-such-user", PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 비활성_계정이면_비밀번호가_맞아도_401() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(INACTIVE_LOGIN_ID, PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void USER_토큰으로_admin_API를_부르면_403() throws Exception {
        mockMvc.perform(get("/api/admin/anything")
                        .header("Authorization", "Bearer " + loginAndGetToken(USER_LOGIN_ID)))
                .andExpect(status().isForbidden());
    }

    @Test
    void ADMIN_토큰이면_admin_API_권한_검사를_통과한다() throws Exception {
        // 아직 admin API가 없어서 404. 401/403이 아니면 Security는 통과한 것
        mockMvc.perform(get("/api/admin/anything")
                        .header("Authorization", "Bearer " + loginAndGetToken(LOGIN_ID)))
                .andExpect(status().isNotFound());
    }

    @Test
    void 아이디를_비우면_400() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody("", PASSWORD)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 토큰_없이_보호된_API를_부르면_401() throws Exception {
        mockMvc.perform(get("/api/anything"))
                .andExpect(status().isUnauthorized());
    }

    private String loginAndGetToken(String loginId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody(loginId, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private String loginBody(String loginId, String password) {
        return """
                {"loginId": "%s", "password": "%s"}
                """.formatted(loginId, password);
    }
}
