package com.jevexplore.server.domain.master.controller;

import com.jayway.jsonpath.JsonPath;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.master.repository.MasterQueryRepository;
import com.jevexplore.server.global.security.JwtProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 고객사 필터 목록 (#88). 로컬 DB에 다른 고객사가 있어도 되게 'ZQ옵션' 행끼리만 순서를 봄 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MasterOptionControllerTest {

    private static final String API = "/api/v1/masters/clients";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtProvider jwtProvider;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private MasterQueryRepository masterQueryRepository;

    private String userToken;

    @BeforeEach
    void setUp() {
        AppUser user = appUserRepository.saveAndFlush(AppUser.create("option-test-user", "hash", "옵션 사용자", UserRole.USER));
        userToken = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());
        jdbc.update("INSERT INTO master.domain (domain_id, name) VALUES ('DZQ9', 'ZQ옵션 도메인')");
        // 표시 이름 순이 코드 순, 내부 이름(name) 순과 다르게: 코드가 제일 큰 곳이 표시 이름은 제일 앞(내부 이름은 제일 뒤),
        // 표시 이름이 같은 두 곳은 코드 역순으로 넣고 내부 이름은 코드와 반대 순서로 (display_name, name으로 바뀌어도 잡게)
        jdbc.update("INSERT INTO master.client (client_id, name, display_name, domain_id) VALUES ('CZQ93', 'ZQ옵션 다', 'ZQ옵션가', 'DZQ9')");
        jdbc.update("INSERT INTO master.client (client_id, name, display_name, domain_id) VALUES ('CZQ92', 'ZQ옵션 가', 'ZQ옵션나', 'DZQ9')");
        jdbc.update("INSERT INTO master.client (client_id, name, display_name, domain_id) VALUES ('CZQ91', 'ZQ옵션 나', 'ZQ옵션나', 'DZQ9')");
    }

    @Test
    void USER도_고객사를_이름_순으로_받는다() throws Exception {
        String body = mockMvc.perform(get(API).header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.result.clients[?(@.clientId == 'CZQ93')].name").value(org.hamcrest.Matchers.contains("ZQ옵션가")))
                .andExpect(jsonPath("$.result.clients[?(@.clientId == 'CZQ91')].name").value(org.hamcrest.Matchers.contains("ZQ옵션나")))
                .andExpect(jsonPath("$.result.clients[?(@.clientId == 'CZQ92')].name").value(org.hamcrest.Matchers.contains("ZQ옵션나")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        List<String> ids = JsonPath.read(body, "$.result.clients[*].clientId");
        // 넣은 세 행만 골라 순서를 봄 (로컬 DB에 비슷한 코드가 있어도 안 깨지게)
        List<String> expected = List.of("CZQ93", "CZQ91", "CZQ92");
        List<String> mine = ids.stream().filter(expected::contains).toList();
        assertThat(mine).containsExactlyElementsOf(expected);
    }

    @Test
    void 마스터가_비어_있으면_빈_배열() throws Exception {
        // 로컬 DB에 다른 고객사가 있어도 되게 저장소 반환값만 비움. 실제 MVC·JSON 설정을 거쳐서 [] 그대로 나오는지
        org.mockito.Mockito.doReturn(List.of()).when(masterQueryRepository).findClientOptions();

        mockMvc.perform(get(API).header("Authorization", "Bearer " + userToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.clients").isArray())
                .andExpect(jsonPath("$.result.clients").isEmpty());
    }

    @Test
    void 토큰이_없으면_401() throws Exception {
        mockMvc.perform(get(API))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH4003"));
    }
}
