package com.jevexplore.server.domain.auth.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 내 정보 API (#79) */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JwtProvider jwtProvider;

    @Test
    void 로그인한_사람의_아이디_이름_역할을_준다() throws Exception {
        AppUser user = appUserRepository.save(AppUser.create("me-test-user", "hash", "내정보 테스트", UserRole.USER));
        String token = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.userId").value(user.getUserId().toString()))
                .andExpect(jsonPath("$.result.loginId").value("me-test-user"))
                .andExpect(jsonPath("$.result.displayName").value("내정보 테스트"))
                .andExpect(jsonPath("$.result.role").value("USER"))
                // 비밀번호 해시 같은 칸은 안 내려감
                .andExpect(jsonPath("$.result.passwordHash").doesNotExist());
    }

    @Test
    void ADMIN도_같은_API로_본다() throws Exception {
        AppUser admin = appUserRepository.save(AppUser.create("me-test-admin", "hash", "관리자 테스트", UserRole.ADMIN));
        String token = jwtProvider.createAccessToken(admin.getUserId(), "ADMIN", admin.getRefreshVersion());

        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.role").value("ADMIN"));
    }

    @Test
    void 토큰이_없으면_401() throws Exception {
        mockMvc.perform(get("/api/v1/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH4003"));
    }
}
