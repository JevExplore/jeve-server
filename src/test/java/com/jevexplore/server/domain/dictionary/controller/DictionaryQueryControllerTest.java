package com.jevexplore.server.domain.dictionary.controller;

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

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 별칭 사전 조회 API (#106). 로컬 DB에 다른 사전이 있어도 안 겹치게 테스트 행은 'ZQ' 이름·코드·별칭으로 넣고 검색어로 거름
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DictionaryQueryControllerTest {

    private static final String API = "/api/v1/admin/dictionary";
    private static final String KEY = "zq사전";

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
        AppUser admin = appUserRepository.saveAndFlush(AppUser.create("dict-test-admin", "hash", "사전 관리자", UserRole.ADMIN));
        AppUser user = appUserRepository.saveAndFlush(AppUser.create("dict-test-user", "hash", "사전 사용자", UserRole.USER));
        adminToken = jwtProvider.createAccessToken(admin.getUserId(), "ADMIN", admin.getRefreshVersion());
        userToken = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());

        jdbc.update("INSERT INTO master.domain (domain_id, name) VALUES ('DZQ1', 'ZQ사전 도메인')");
        jdbc.update("""
                INSERT INTO master.client (client_id, name, display_name, abbr, domain_id)
                VALUES ('CZQ1', 'ZQ사전 주식회사', 'ZQ사전', 'ZQD', 'DZQ1')
                """);
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ1', 'ZQ사전 Boot', 'ZQ 분류')");
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ2', 'ZQ사전 Cloud', 'ZQ 분류')");
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZQ3', 'ZQ사전 별칭없음', 'ZQ 분류')");
        jdbc.update("""
                INSERT INTO master.role (role_id, name, role_group, full_name, ko_name)
                VALUES ('RZQ1', 'ZQD', 'ZQ그룹', 'ZQ Dictionary', 'ZQ사전 역할')
                """);
        // SZQ1: 활성 2개 + 막힌 1개 + 새 revision에서 끈 1개. SZQ3은 별칭 없음
        alias("tech", "zq사전 boot", "SZQ1", "active", null);
        alias("tech", "zqboot", "SZQ1", "active", null);
        alias("tech", "zq-b", "SZQ1", "blocked", "AMBIGUOUS");
        UUID retired = alias("tech", "zq old", "SZQ1", "active", null);
        revision(retired, 2, "tech", "zq old", "SZQ1", "inactive");
        alias("tech", "zq사전 cloud", "SZQ2", "active", null);
        alias("client", "zq사전 주식회사", "CZQ1", "active", null);
        alias("role", "zq사전 역할", "RZQ1", "active", null);
    }

    @Test
    void 종류_순서로_코드별_활성_별칭을_묶어_주고_종류별_개수를_센다() throws Exception {
        list("?query=" + KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.total").value(4))
                .andExpect(jsonPath("$.result.counts.client").value(1))
                .andExpect(jsonPath("$.result.counts.tech").value(2))
                .andExpect(jsonPath("$.result.counts.role").value(1))
                .andExpect(jsonPath("$.result.entries[0].type").value("client"))
                .andExpect(jsonPath("$.result.entries[0].code").value("CZQ1"))
                .andExpect(jsonPath("$.result.entries[0].name").value("ZQ사전"))
                .andExpect(jsonPath("$.result.entries[0].category").value("ZQ사전 도메인"))
                .andExpect(jsonPath("$.result.entries[1].type").value("tech"))
                .andExpect(jsonPath("$.result.entries[1].code").value("SZQ1"))
                .andExpect(jsonPath("$.result.entries[1].category").value("ZQ 분류"))
                // 막힌 것, 끈 것은 빠지고 글자 코드 순
                .andExpect(jsonPath("$.result.entries[1].aliases", contains("zqboot", "zq사전 boot")))
                .andExpect(jsonPath("$.result.entries[2].code").value("SZQ2"))
                .andExpect(jsonPath("$.result.entries[3].type").value("role"))
                .andExpect(jsonPath("$.result.entries[3].category").value("ZQ그룹"));
    }

    @Test
    void 활성_별칭이_없는_코드는_안_나온다() throws Exception {
        list("?type=tech&query=별칭없음").andExpect(jsonPath("$.result.total").value(0));
    }

    @Test
    void 코드_이름_별칭으로_찾고_대소문자를_가리지_않는다() throws Exception {
        list("?query=szq2").andExpect(jsonPath("$.result.entries[0].code").value("SZQ2"));
        list("?query=ZQ사전 Cloud").andExpect(jsonPath("$.result.entries[0].code").value("SZQ2"));
        // 별칭으로만 걸림 (이름·코드엔 없는 글자)
        list("?query=ZQBOOT")
                .andExpect(jsonPath("$.result.total").value(1))
                .andExpect(jsonPath("$.result.entries[0].code").value("SZQ1"));
        // 막힌 별칭으로는 안 걸림
        list("?query=zq-b").andExpect(jsonPath("$.result.total").value(0));
    }

    @Test
    void 종류로_거르면_그_종류만_주고_counts는_전_종류() throws Exception {
        list("?type=tech&query=" + KEY)
                .andExpect(jsonPath("$.result.total").value(2))
                .andExpect(jsonPath("$.result.counts.client").value(1))
                .andExpect(jsonPath("$.result.entries.length()").value(2))
                .andExpect(jsonPath("$.result.entries[0].code").value("SZQ1"));
    }

    @Test
    void 대상을_옮긴_규칙은_새_대상에만_붙는다() throws Exception {
        UUID moved = alias("tech", "zq move", "SZQ1", "active", null);
        revision(moved, 2, "tech", "zq move", "SZQ2", "active");
        list("?type=tech&query=" + KEY)
                .andExpect(jsonPath("$.result.entries[0].aliases", contains("zqboot", "zq사전 boot")))
                .andExpect(jsonPath("$.result.entries[1].aliases", contains("zq move", "zq사전 cloud")));
    }

    @Test
    void 끈_규칙을_다시_켜면_다시_나온다() throws Exception {
        UUID retired = jdbc.queryForObject(
                "SELECT rule_id FROM dictionary.rule_version WHERE alias_key = 'zq old' AND revision = 2", UUID.class);
        revision(retired, 3, "tech", "zq old", "SZQ1", "active");
        list("?type=tech&query=" + KEY)
                .andExpect(jsonPath("$.result.entries[0].aliases", contains("zq old", "zqboot", "zq사전 boot")));
    }

    @Test
    void 버전은_catalog에서_읽고_없으면_null() throws Exception {
        jdbc.update("DELETE FROM dictionary.catalog");
        list("?query=" + KEY).andExpect(jsonPath("$.result.version").value(nullValue()));
        jdbc.update("INSERT INTO dictionary.catalog (catalog_id, revision, dictionary_version) VALUES (1, 1, '9.9.9')");
        list("?query=" + KEY).andExpect(jsonPath("$.result.version").value("9.9.9"));
    }

    @Test
    void 원래_표기가_있으면_표기로_주고_없거나_비거나_공백뿐이면_조회_키로_준다() throws Exception {
        // V6 alias_text. SZQ2: 표기 있음 1개, 빈 표기 1개(키로), 표기 없음 1개(setUp의 'zq사전 cloud')
        UUID shown = alias("tech", "zq  cloud native", "SZQ2", "active", null);
        jdbc.update("UPDATE dictionary.rule_version SET alias_text = 'ZQ  Cloud Native' WHERE rule_id = ?", shown);
        UUID blank = alias("tech", "zqc", "SZQ2", "active", null);
        jdbc.update("UPDATE dictionary.rule_version SET alias_text = '' WHERE rule_id = ?", blank);
        // 공백뿐인 표기도 빈 것으로 봄 (화면에 빈칸 별칭이 안 나오게)
        UUID spaces = alias("tech", "zqs", "SZQ2", "active", null);
        jdbc.update("UPDATE dictionary.rule_version SET alias_text = '   ' WHERE rule_id = ?", spaces);
        list("?type=tech&query=" + KEY)
                .andExpect(jsonPath("$.result.entries[1].code").value("SZQ2"))
                .andExpect(jsonPath("$.result.entries[1].aliases", contains("ZQ  Cloud Native", "zqc", "zqs", "zq사전 cloud")));
    }

    @Test
    void 원래_표기로도_조회_키로도_찾는다() throws Exception {
        UUID shown = alias("tech", "zq native", "SZQ2", "active", null);
        jdbc.update("UPDATE dictionary.rule_version SET alias_text = 'ZQ-Native!' WHERE rule_id = ?", shown);
        // 표기로만 있는 글자, 키로만 있는 글자
        list("?query=zq-native!").andExpect(jsonPath("$.result.entries[0].code").value("SZQ2"));
        list("?query=zq native")
                .andExpect(jsonPath("$.result.total").value(1))
                .andExpect(jsonPath("$.result.entries[0].aliases", contains("ZQ-Native!", "zq사전 cloud")));
    }

    @Test
    void 페이지로_나누고_아주_큰_페이지는_빈_배열() throws Exception {
        list("?query=" + KEY + "&size=2&page=1")
                .andExpect(jsonPath("$.result.total").value(4))
                .andExpect(jsonPath("$.result.page").value(1))
                .andExpect(jsonPath("$.result.size").value(2))
                .andExpect(jsonPath("$.result.entries.length()").value(2))
                .andExpect(jsonPath("$.result.entries[0].code").value("SZQ2"));
        list("?query=" + KEY + "&page=10737419&size=200")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries.length()").value(0));
    }

    @Test
    void 종류가_틀리거나_페이지_범위를_벗어나면_400() throws Exception {
        list("?type=project").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON400"));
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

    private UUID alias(String entityType, String key, String target, String status, String blockReason) {
        UUID ruleId = jdbc.queryForObject("INSERT INTO dictionary.rule DEFAULT VALUES RETURNING rule_id", UUID.class);
        jdbc.update("INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, " + column(entityType)
                        + ", origin, status, block_reason) VALUES (?, 1, ?, ?, ?, 'baseline', ?, ?)",
                ruleId, entityType, key, target, status, blockReason);
        return ruleId;
    }

    private void revision(UUID ruleId, long revision, String entityType, String key, String target, String status) {
        jdbc.update("INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, " + column(entityType)
                        + ", origin, status) VALUES (?, ?, ?, ?, ?, 'baseline', ?)",
                ruleId, revision, entityType, key, target, status);
    }

    private static String column(String entityType) {
        return switch (entityType) {
            case "client" -> "client_id";
            case "role" -> "role_id";
            default -> "tech_id";
        };
    }
}
