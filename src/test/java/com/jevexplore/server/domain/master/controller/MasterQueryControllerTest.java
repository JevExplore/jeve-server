package com.jevexplore.server.domain.master.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 마스터 조회 API (#83). 로컬 DB에 다른 마스터가 있어도 안 겹치게 테스트 행은 'ZQ' 이름·코드로 넣고 검색어로 거름
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MasterQueryControllerTest {

    private static final String API = "/api/v1/admin/masters";
    private static final String KEY = "ZQ마스터";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtProvider jwtProvider;

    private String adminToken;
    private String userToken;

    @BeforeEach
    void setUp() {
        AppUser admin = appUserRepository.saveAndFlush(AppUser.create("master-test-admin", "hash", "마스터 관리자", UserRole.ADMIN));
        AppUser user = appUserRepository.saveAndFlush(AppUser.create("master-test-user", "hash", "마스터 사용자", UserRole.USER));
        adminToken = jwtProvider.createAccessToken(admin.getUserId(), "ADMIN", admin.getRefreshVersion());
        userToken = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());

        jdbc.update("INSERT INTO master.domain (domain_id, name) VALUES ('DZQ1', 'ZQ마스터 도메인')");
        jdbc.update("""
                INSERT INTO master.client (client_id, name, display_name, abbr, domain_id)
                VALUES ('CZQ1', 'ZQ마스터 주식회사', 'ZQ마스터', 'ZQM', 'DZQ1')
                """);
        jdbc.update("""
                INSERT INTO master.program (program_id, name, client_id, type)
                VALUES ('BZQ1', 'ZQ마스터 사업 묶음', 'CZQ1', '단계형')
                """);
        jdbc.update("""
                INSERT INTO master.project (project_id, name, client_id, domain_id, program_id, contract_start, contract_end)
                VALUES ('PZQ1', 'ZQ마스터 차세대 1차', 'CZQ1', 'DZQ1', 'BZQ1', DATE '2024-04-01', DATE '2025-03-31')
                """);
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ1', 'ZQ마스터 Boot', 'ZQ 분류')");
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ2', 'ZQ마스터 Cloud', 'ZQ 분류')");
        jdbc.update("""
                INSERT INTO master.role (role_id, name, role_group, full_name, ko_name)
                VALUES ('RZQ1', 'ZQM', 'ZQ그룹', 'ZQ Master', 'ZQ마스터 역할')
                """);
        // 별칭: SZQ1에 활성 2개 + 막힌 1개, 활성이던 규칙이 새 revision에서 inactive가 된 것 1개
        alias("tech", "zq boot", "SZQ1", "active", null, 1);
        alias("tech", "zqboot", "SZQ1", "active", null, 1);
        alias("tech", "zq-b", "SZQ1", "blocked", "AMBIGUOUS", 1);
        UUID retired = alias("tech", "zq old", "SZQ1", "active", null, 1);
        jdbc.update("""
                INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, tech_id, origin, status)
                VALUES (?, 2, 'tech', 'zq old', 'SZQ1', 'baseline', 'inactive')
                """, retired);
        alias("client", "zqm 주식회사", "CZQ1", "active", null, 1);
    }

    @Test
    void 전체_종류를_탭_순서로_주고_종류별_개수를_센다() throws Exception {
        list("?query=" + KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.total").value(7))
                .andExpect(jsonPath("$.result.counts.client").value(1))
                .andExpect(jsonPath("$.result.counts.project").value(1))
                .andExpect(jsonPath("$.result.counts.tech").value(2))
                .andExpect(jsonPath("$.result.counts.role").value(1))
                .andExpect(jsonPath("$.result.counts.domain").value(1))
                .andExpect(jsonPath("$.result.counts.program").value(1))
                .andExpect(jsonPath("$.result.entries[0].type").value("client"))
                .andExpect(jsonPath("$.result.entries[0].code").value("CZQ1"))
                .andExpect(jsonPath("$.result.entries[0].name").value("ZQ마스터"))
                .andExpect(jsonPath("$.result.entries[0].category").value("ZQ마스터 도메인"))
                .andExpect(jsonPath("$.result.entries[0].aliasCount").value(1))
                .andExpect(jsonPath("$.result.entries[1].type").value("project"))
                .andExpect(jsonPath("$.result.entries[1].category").value("ZQ마스터 · 2024.04 – 2025.03"))
                .andExpect(jsonPath("$.result.entries[1].aliasCount").value(nullValue()))
                .andExpect(jsonPath("$.result.entries[6].type").value("program"))
                .andExpect(jsonPath("$.result.entries[6].category").value("ZQ마스터 · 단계형"));
    }

    @Test
    void 종류로_거르면_그_종류만_주고_별칭은_최신_revision의_active만_센다() throws Exception {
        list("?type=tech&query=" + KEY)
                .andExpect(jsonPath("$.result.total").value(2))
                .andExpect(jsonPath("$.result.counts.client").value(1))
                .andExpect(jsonPath("$.result.entries.length()").value(2))
                .andExpect(jsonPath("$.result.entries[0].code").value("SZQ1"))
                .andExpect(jsonPath("$.result.entries[0].category").value("ZQ 분류"))
                .andExpect(jsonPath("$.result.entries[0].aliasCount").value(2))
                .andExpect(jsonPath("$.result.entries[1].aliasCount").value(0));
    }

    @Test
    void 코드_약어_한글_이름으로도_찾고_대소문자를_가리지_않는다() throws Exception {
        list("?query=szq2").andExpect(jsonPath("$.result.entries[0].code").value("SZQ2"));
        list("?query=zqm&type=client").andExpect(jsonPath("$.result.entries[0].code").value("CZQ1"));
        list("?query=ZQ마스터 역할").andExpect(jsonPath("$.result.entries[0].code").value("RZQ1"));
        // 두 칸(코드 + 이름)에 걸친 검색어는 안 걸림
        list("?query=SZQ1 ZQ마스터").andExpect(jsonPath("$.result.total").value(0));
        // %, _ 는 글자 그대로 (모든 행에 걸리지 않게)
        // 이스케이프가 없으면 %는 모든 ZQ 행, _는 'ZQ마스터 Boot' 같은 행에도 걸림
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ3', 'ZQ마스터%a', 'ZQ 분류')");
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ4', 'ZQ마스터_b', 'ZQ 분류')");
        String[][] cases = {{KEY + "%", "SZQ3"}, {KEY + "_", "SZQ4"}};
        for (String[] c : cases) {
            // URI 변수로 넣어야 %가 인코딩돼서 그대로 감
            mockMvc.perform(get(API + "?type=tech&query={query}", c[0]).header("Authorization", "Bearer " + adminToken))
                    .andExpect(jsonPath("$.result.total").value(1))
                    .andExpect(jsonPath("$.result.entries[0].code").value(c[1]));
        }
    }

    @Test
    void 아무것도_안_주면_검색_없이_첫_페이지_50개() throws Exception {
        long techCount = jdbc.queryForObject("SELECT COUNT(*) FROM master.tech", Long.class);
        list("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.page").value(0))
                .andExpect(jsonPath("$.result.size").value(50))
                .andExpect(jsonPath("$.result.counts.tech").value(techCount));
    }

    @Test
    void 페이지로_나눈다() throws Exception {
        list("?query=" + KEY + "&size=3&page=1")
                .andExpect(jsonPath("$.result.total").value(7))
                .andExpect(jsonPath("$.result.page").value(1))
                .andExpect(jsonPath("$.result.size").value(3))
                .andExpect(jsonPath("$.result.entries.length()").value(3))
                .andExpect(jsonPath("$.result.entries[0].code").value("SZQ2"));
    }

    @Test
    void 별칭_대상은_규칙_종류에_맞는_칸에서_읽는다() throws Exception {
        // tech 규칙인데 client_id까지 차 있음 → tech_id(SZQ2)로 셈
        UUID ruleId = jdbc.queryForObject("INSERT INTO dictionary.rule DEFAULT VALUES RETURNING rule_id", UUID.class);
        jdbc.update("""
                INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, client_id, tech_id, origin, status)
                VALUES (?, 1, 'tech', 'zq cloud', 'CZQ1', 'SZQ2', 'baseline', 'active')
                """, ruleId);
        list("?type=tech&query=" + KEY)
                .andExpect(jsonPath("$.result.entries[1].code").value("SZQ2"))
                .andExpect(jsonPath("$.result.entries[1].aliasCount").value(1));
        list("?type=client&query=" + KEY).andExpect(jsonPath("$.result.entries[0].aliasCount").value(1));
    }

    @Test
    void 대상을_옮긴_규칙은_예전_대상에_안_센다() throws Exception {
        // 리비전 1은 SZQ1, 리비전 2는 SZQ2 (둘 다 active) → SZQ1 2개 그대로, SZQ2 1개
        UUID moved = alias("tech", "zq move", "SZQ1", "active", null, 1);
        jdbc.update("""
                INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, tech_id, origin, status)
                VALUES (?, 2, 'tech', 'zq move', 'SZQ2', 'baseline', 'active')
                """, moved);
        list("?type=tech&query=" + KEY + "&size=1&page=0").andExpect(jsonPath("$.result.entries[0].aliasCount").value(2));
        list("?type=tech&query=" + KEY + "&size=1&page=1").andExpect(jsonPath("$.result.entries[0].aliasCount").value(1));
    }

    @Test
    void 아주_큰_페이지는_빈_배열() throws Exception {
        list("?query=" + KEY + "&page=10737419&size=200")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.total").value(7))
                .andExpect(jsonPath("$.result.entries.length()").value(0));
    }

    @Test
    void 종류가_다르면_코드가_같아도_별칭_수가_안_섞인다() throws Exception {
        // 기술 SZQ1과 같은 코드의 고객사 (코드는 테이블 안에서만 고유)
        jdbc.update("INSERT INTO master.client (client_id, name, display_name, domain_id) VALUES ('SZQ1', 'ZQ마스터 같은코드', 'ZQ마스터 같은코드', 'DZQ1')");
        list("?type=client&query=같은코드")
                .andExpect(jsonPath("$.result.entries[0].code").value("SZQ1"))
                .andExpect(jsonPath("$.result.entries[0].aliasCount").value(0));
    }

    @Test
    void 종류가_틀리거나_페이지_범위를_벗어나면_400() throws Exception {
        list("?type=job").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON400"));
        list("?size=0").andExpect(status().isBadRequest());
        list("?size=201").andExpect(status().isBadRequest());
        list("?page=-1").andExpect(status().isBadRequest());
        list("?query=" + "a".repeat(101)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON400"));
        mockMvc.perform(get(API).param("query", "a\u0000b").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void USER는_403() throws Exception {
        mockMvc.perform(get(API).header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH4004"));
    }

    private ResultActions list(String query) throws Exception {
        return mockMvc.perform(get(API + query).header("Authorization", "Bearer " + adminToken));
    }

    private UUID alias(String entityType, String key, String target, String status, String blockReason, long revision) {
        UUID ruleId = jdbc.queryForObject("INSERT INTO dictionary.rule DEFAULT VALUES RETURNING rule_id", UUID.class);
        String column = switch (entityType) {
            case "client" -> "client_id";
            case "role" -> "role_id";
            default -> "tech_id";
        };
        jdbc.update("INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, " + column
                        + ", origin, status, block_reason) VALUES (?, ?, ?, ?, ?, 'baseline', ?, ?)",
                ruleId, revision, entityType, key, target, status, blockReason);
        return ruleId;
    }
}
