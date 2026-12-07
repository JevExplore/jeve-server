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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 별칭 사전 편집 API (#127) 통합 테스트 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DictionaryEditControllerTest {

    private static final String ALIASES_API = "/api/v1/admin/dictionary/aliases";
    private static final String DEACTIVATE_API = "/api/v1/admin/dictionary/aliases/deactivate";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtProvider jwtProvider;

    private AppUser admin;
    private String adminToken;
    private String userToken;

    @BeforeEach
    void setUp() {
        admin = appUserRepository.saveAndFlush(AppUser.create("dict-edit-admin", "hash", "편집 관리자", UserRole.ADMIN));
        AppUser user = appUserRepository.saveAndFlush(AppUser.create("dict-edit-user", "hash", "편집 사용자", UserRole.USER));
        adminToken = jwtProvider.createAccessToken(admin.getUserId(), "ADMIN", admin.getRefreshVersion());
        userToken = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());

        jdbc.update("INSERT INTO master.domain (domain_id, name) VALUES ('DZE1', 'ZE 도메인')");
        jdbc.update("""
                INSERT INTO master.client (client_id, name, display_name, abbr, domain_id)
                VALUES ('CZE1', 'ZE 고객사1', 'ZE고객1', 'ZE1', 'DZE1'),
                       ('CZE2', 'ZE 고객사2', 'ZE고객2', 'ZE2', 'DZE1')
                """);
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZE1', 'ZE Spring', 'ZE 분류')");
        jdbc.update("""
                INSERT INTO master.role (role_id, name, role_group, full_name, ko_name)
                VALUES ('RZE1', 'ZPM', 'ZE그룹', 'ZE PM', 'ZE 프로젝트매니저')
                """);
    }

    @Test
    void 다른_코드의_이름과_겹치면_거절하고_같은_코드의_이름은_허용한다() throws Exception {
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZE2', 'ZE Boot', 'ZE 분류')");
        jdbc.update("""
                INSERT INTO master.role (role_id, name, role_group, full_name, ko_name)
                VALUES ('RZE2', 'ZE QA', 'ZE그룹', 'ZE Quality', 'ZE 품질관리자')
                """);
        for (String body : java.util.List.of(
                "{\"type\":\"client\",\"code\":\"CZE1\",\"alias\":\"ZE   고객사2\"}",
                "{\"type\":\"client\",\"code\":\"CZE1\",\"alias\":\"ze고객2\"}",
                "{\"type\":\"client\",\"code\":\"CZE1\",\"alias\":\"ze2\"}",
                "{\"type\":\"tech\",\"code\":\"SZE1\",\"alias\":\"ze boot\"}",
                "{\"type\":\"role\",\"code\":\"RZE1\",\"alias\":\"ze quality\"}",
                "{\"type\":\"role\",\"code\":\"RZE1\",\"alias\":\"ZE 품질관리자\"}")) {
            mockMvc.perform(post(ALIASES_API).header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DICTIONARY4091"));
        }
        mockMvc.perform(post(ALIASES_API).header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"tech\",\"code\":\"SZE1\",\"alias\":\"ze spring\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void 관리자만_별칭을_추가하거나_끌_수_있다() throws Exception {
        String body = """
                {"type": "client", "code": "CZE1", "alias": "ZE 텔레콤"}
                """;
        mockMvc.perform(post(ALIASES_API).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(DEACTIVATE_API)
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void 잘못된_입력과_없는_마스터와_금지_표기는_거절한다() throws Exception {
        // 잘못된 type
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"project\", \"code\": \"CZE1\", \"alias\": \"ZE별칭\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"));

        // 공백 alias / NUL 문자
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"   \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"bad\\u0000text\"}"))
                .andExpect(status().isBadRequest());

        // 없는 마스터 코드 → 404 DICTIONARY4041
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"C9999\", \"alias\": \"ZE없는고객\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DICTIONARY4041"));

        // NEVER_REGISTER (role: 팀장, Architect / tech: 사업관리) → 409 DICTIONARY4091
        for (String req : java.util.List.of(
                "{\"type\": \"role\", \"code\": \"RZE1\", \"alias\": \"팀장\"}",
                "{\"type\": \"role\", \"code\": \"RZE1\", \"alias\": \"  Architect  \"}",
                "{\"type\": \"tech\", \"code\": \"SZE1\", \"alias\": \"사업관리\"}"
        )) {
            mockMvc.perform(post(ALIASES_API)
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(req))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DICTIONARY4091"));
        }
    }

    @Test
    void 별칭_추가와_비활성화와_재활성화가_리비전과_카탈로그와_재판정_작업을_남긴다() throws Exception {
        long revBefore = currentCatalogRevision();

        // NFD 한글 + 대소문자 + 연속 공백 -> NFC 보존 + lookup_key 정규화
        String nfdAlias = "  " + Normalizer.normalize("ZE  텔레콤", Normalizer.Form.NFD) + "  ";
        String expectedNfc = Normalizer.normalize("ZE  텔레콤", Normalizer.Form.NFC);

        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"" + nfdAlias + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.revision").value(1))
                .andExpect(jsonPath("$.result.type").value("client"))
                .andExpect(jsonPath("$.result.code").value("CZE1"))
                .andExpect(jsonPath("$.result.alias").value(expectedNfc))
                .andExpect(jsonPath("$.result.aliasKey").value("ze 텔레콤"))
                .andExpect(jsonPath("$.result.status").value("active"))
                .andExpect(jsonPath("$.result.catalogRevision").value(revBefore + 1))
                .andExpect(jsonPath("$.result.refreshJobId").isNotEmpty());

        Map<String, Object> v1 = jdbc.queryForMap("""
                SELECT rule_id, revision, alias_key, alias_text, client_id, origin, status, conditions::text AS cond
                  FROM dictionary.rule_version
                 WHERE entity_type = 'client' AND alias_key = 'ze 텔레콤' AND revision = 1
                """);
        UUID ruleId = (UUID) v1.get("rule_id");
        assertThat(v1.get("origin")).isEqualTo("user2");
        assertThat(v1.get("status")).isEqualTo("active");
        assertThat(v1.get("client_id")).isEqualTo("CZE1");
        assertThat((String) v1.get("cond")).contains(admin.getUserId().toString());

        Integer jobCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ops.refresh_job WHERE trigger_type = 'RULE_CHANGE' AND rule_id = ? AND status = 'pending'",
                Integer.class, ruleId);
        assertThat(jobCount).isEqualTo(1);

        // 조회 API에 바로 보임
        mockMvc.perform(get("/api/v1/admin/dictionary")
                        .param("type", "client")
                        .param("query", "CZE1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries[0].aliases", hasItem(expectedNfc)));

        // 같은 코드 중복 등록 (대소문자·공백 달라도 같은 키) → 409 DICTIONARY4092
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"ze 텔레콤\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DICTIONARY4092"));

        // 다른 코드 충돌 등록 → 409 DICTIONARY4091
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE2\", \"alias\": \"ZE 텔레콤\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DICTIONARY4091"));

        // 비활성화(끄기) → revision 2, status='inactive', 물리 삭제 없음
        mockMvc.perform(patch(DEACTIVATE_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"ZE 텔레콤\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.ruleId").value(ruleId.toString()))
                .andExpect(jsonPath("$.result.revision").value(2))
                .andExpect(jsonPath("$.result.status").value("inactive"))
                .andExpect(jsonPath("$.result.catalogRevision").value(revBefore + 2));

        Integer versionCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM dictionary.rule_version WHERE rule_id = ?", Integer.class, ruleId);
        assertThat(versionCount).isEqualTo(2);

        // 조회 API에서 사라짐
        mockMvc.perform(get("/api/v1/admin/dictionary")
                        .param("type", "client")
                        .param("query", "CZE1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries").isEmpty());

        // 이미 꺼진 별칭을 다시 끄면 404 DICTIONARY4042
        mockMvc.perform(patch(DEACTIVATE_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"ZE 텔레콤\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DICTIONARY4042"));

        // 재활성화(다른 코드 CZE2로 다시 추가) → 같은 rule_id에 revision 3으로 active
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE2\", \"alias\": \"ZE 텔레콤\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.ruleId").value(ruleId.toString()))
                .andExpect(jsonPath("$.result.revision").value(3))
                .andExpect(jsonPath("$.result.code").value("CZE2"))
                .andExpect(jsonPath("$.result.status").value("active"))
                .andExpect(jsonPath("$.result.catalogRevision").value(revBefore + 3));

        mockMvc.perform(get("/api/v1/admin/dictionary")
                        .param("type", "client")
                        .param("query", "CZE2")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries[0].aliases", hasItem("ZE 텔레콤")));
    }

    @Test
    void 막힌_규칙은_추가할_수_없다() throws Exception {
        UUID blockedId = jdbc.queryForObject(
                "INSERT INTO dictionary.rule DEFAULT VALUES RETURNING rule_id", UUID.class);
        jdbc.update("""
                INSERT INTO dictionary.rule_version
                  (rule_id, revision, entity_type, alias_key, alias_text, tech_id, origin, status, block_reason)
                VALUES (?, 1, 'tech', 'ze-blocked', 'ZE-Blocked', 'SZE1', 'jev', 'blocked', 'AMBIGUOUS')
                """, blockedId);

        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"tech\", \"code\": \"SZE1\", \"alias\": \"ZE-Blocked\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DICTIONARY4091"));

        mockMvc.perform(get("/api/v1/admin/dictionary")
                        .param("type", "tech")
                        .param("query", "SZE1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries[*].aliases[*]", not(hasItem("ZE-Blocked"))));
    }

    @Test
    void 앞뒤_NBSP와_전각공백과_탭을_정리해_저장하고_비활성화_건수를_돌려준다() throws Exception {
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"\\u00A0ZE\\t\\u3000NBSP\\u00A0\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.alias").value("ZE\t\u3000NBSP"))
                .andExpect(jsonPath("$.result.aliasKey").value("ze nbsp"))
                .andExpect(jsonPath("$.result.affectedCount").value(1));

        // NBSP만 있는 입력은 공백으로 취급해 400
        mockMvc.perform(post(ALIASES_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"\\u00A0\\u3000\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch(DEACTIVATE_API)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"client\", \"code\": \"CZE1\", \"alias\": \"\\u00A0ze nbsp\\u00A0\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("inactive"))
                .andExpect(jsonPath("$.result.affectedCount").value(1));
    }

    private long currentCatalogRevision() {
        return jdbc.query(
                "SELECT revision FROM dictionary.catalog WHERE catalog_id = 1",
                rs -> rs.next() ? rs.getLong("revision") : 0L
        );
    }
}
