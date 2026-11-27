package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.bootstrap-admin.login-id=boot-admin",
        "app.bootstrap-admin.password=boot-admin-pass-1234",
        "app.bootstrap-admin.display-name=초기 관리자"
})
@AutoConfigureMockMvc
@Transactional
class AdminBootstrapRunnerTest {

    private static final String LOGIN_ID = "boot-admin";
    private static final String PASSWORD = "boot-admin-pass-1234";

    @Autowired
    private AdminBootstrapRunner runner;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        // 로컬 시드에 활성 ADMIN(admin)이 있어서 기동할 때는 건너뜀. 테스트마다 ADMIN 0명 상태를 만듦
        jdbcTemplate.update("UPDATE auth.app_user SET is_active = false WHERE user_role = 'ADMIN'");
    }

    @Test
    void 활성_ADMIN이_없으면_초기_관리자를_만들고_로그인된다() throws Exception {
        runner.run(null);

        AppUser created = appUserRepository.findByLoginId(LOGIN_ID).orElseThrow();
        assertThat(created.getUserRole()).isEqualTo(UserRole.ADMIN);
        assertThat(created.isActive()).isTrue();
        assertThat(created.getDisplayName()).isEqualTo("초기 관리자");
        assertThat(passwordEncoder.matches(PASSWORD, created.getPasswordHash())).isTrue();

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"" + LOGIN_ID + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.role").value("ADMIN"));
    }

    @Test
    void 활성_ADMIN이_있으면_아무것도_안_만든다() {
        jdbcTemplate.update("UPDATE auth.app_user SET is_active = true WHERE login_id = 'admin'");

        runner.run(null);

        assertThat(appUserRepository.findByLoginId(LOGIN_ID)).isEmpty();
    }

    @Test
    void 다시_돌려도_비밀번호를_덮어쓰지_않는다() {
        runner.run(null);
        String firstHash = appUserRepository.findByLoginId(LOGIN_ID).orElseThrow().getPasswordHash();

        runner.run(null);

        assertThat(appUserRepository.findByLoginId(LOGIN_ID).orElseThrow().getPasswordHash()).isEqualTo(firstHash);
    }

    @Test
    void 같은_아이디의_다른_계정이_있으면_건드리지_않는다() {
        jdbcTemplate.update("""
                INSERT INTO auth.app_user (login_id, password_hash, display_name, user_role)
                VALUES (?, 'existing-hash', '기존 사용자', 'USER')
                """, LOGIN_ID);

        runner.run(null);

        AppUser existing = appUserRepository.findByLoginId(LOGIN_ID).orElseThrow();
        assertThat(existing.getUserRole()).isEqualTo(UserRole.USER);
        assertThat(existing.getPasswordHash()).isEqualTo("existing-hash");
    }

    @Test
    void 같은_아이디의_비활성_ADMIN이_있어도_건드리지_않는다() {
        // 활성 ADMIN은 0명이지만 다시 살리지 않음. 운영자가 다른 아이디로 Secret을 다시 만들어야 하는 상황
        jdbcTemplate.update("""
                INSERT INTO auth.app_user (login_id, password_hash, display_name, user_role, is_active)
                VALUES (?, 'old-admin-hash', '예전 관리자', 'ADMIN', false)
                """, LOGIN_ID);

        runner.run(null);

        AppUser existing = appUserRepository.findByLoginId(LOGIN_ID).orElseThrow();
        assertThat(existing.isActive()).isFalse();
        assertThat(existing.getPasswordHash()).isEqualTo("old-admin-hash");
        assertThat(appUserRepository.existsByUserRoleAndActiveTrue(UserRole.ADMIN)).isFalse();
    }

    @Test
    void 아이디가_비어_있으면_꺼진다() {
        assertThat(new AdminBootstrapProperties("", null, null).enabled()).isFalse();
        assertThat(new AdminBootstrapProperties(null, null, null).enabled()).isFalse();
    }

    @Test
    void 켜져_있는데_비밀번호가_짧거나_72바이트를_넘으면_뜰_때_막는다() {
        assertThatThrownBy(() -> new AdminBootstrapProperties("boot-admin", "short", null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AdminBootstrapProperties("boot-admin", "가".repeat(25), null))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AdminBootstrapProperties("a".repeat(101), PASSWORD, null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void toString에_비밀번호가_안_나온다() {
        assertThat(new AdminBootstrapProperties("boot-admin", PASSWORD, null).toString())
                .doesNotContain(PASSWORD)
                .contains("****");
    }
}
