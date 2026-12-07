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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 마스터 추가 API (#150). 기존 마스터와 안 겹치게 테스트 행은 'ZM' 이름·코드로 넣음 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MasterEditControllerTest {

    private static final String API = "/api/v1/admin/masters";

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
        admin = appUserRepository.saveAndFlush(AppUser.create("master-edit-admin", "hash", "추가 관리자", UserRole.ADMIN));
        AppUser user = appUserRepository.saveAndFlush(AppUser.create("master-edit-user", "hash", "추가 사용자", UserRole.USER));
        adminToken = jwtProvider.createAccessToken(admin.getUserId(), "ADMIN", admin.getRefreshVersion());
        userToken = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());

        jdbc.update("INSERT INTO master.domain (domain_id, name) VALUES ('DZM1', 'ZM 도메인')");
        jdbc.update("""
                INSERT INTO master.client (client_id, name, display_name, abbr, domain_id)
                VALUES ('CZM1', 'ZM 주식회사', 'ZM고객', 'ZMC', 'DZM1')
                """);
        jdbc.update("INSERT INTO master.program (program_id, name, client_id, type) VALUES ('BZM1', 'ZM 사업 묶음', 'CZM1', '일반')");
        jdbc.update("""
                INSERT INTO master.project (project_id, name, client_id, domain_id, contract_start, contract_end)
                VALUES ('PZM1', 'ZM 차세대 구축', 'CZM1', 'DZM1', DATE '2024-01-01', DATE '2024-12-31')
                """);
        jdbc.update("INSERT INTO master.tech (tech_id, name, category) VALUES ('SZM1', 'ZM Boot', 'ZM 분류')");
        jdbc.update("""
                INSERT INTO master.role (role_id, name, role_group, full_name, ko_name)
                VALUES ('RZM1', 'ZMPM', '관리', 'ZM Project Manager', 'ZM 프로젝트관리자')
                """);
    }

    @Test
    void 관리자만_마스터를_추가할_수_있다() throws Exception {
        String body = "{\"type\": \"tech\", \"name\": \"ZM 권한\", \"category\": \"ZM 분류\"}";
        mockMvc.perform(post(API).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(API).header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void 프로젝트를_다음_번호로_추가하고_변경_기록을_남긴다() throws Exception {
        // 꼴이 다른 코드(PZM1)는 번호에서 빠지고, 숫자 코드 중 가장 큰 것 + 1
        jdbc.update("""
                INSERT INTO master.project (project_id, name, client_id, domain_id, contract_start, contract_end)
                VALUES ('P8990', 'ZM 번호 기준', 'CZM1', 'DZM1', DATE '2024-01-01', DATE '2024-12-31')
                """);
        String expected = nextCode("project", "P");

        create("""
                {"type": "project", "name": "  ZM 보상 시스템 고도화  ", "clientId": "CZM1", "domainId": "DZM1",
                 "programId": "BZM1", "contractStart": "2026-01-01", "contractEnd": "2026-12-31",
                 "category": "project에는 없는 칸이라 무시"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isSuccess").value(true))
                .andExpect(jsonPath("$.result.type").value("project"))
                .andExpect(jsonPath("$.result.code").value(expected))
                .andExpect(jsonPath("$.result.name").value("ZM 보상 시스템 고도화"))
                .andExpect(jsonPath("$.result.category").value("ZM고객 · 2026.01 – 2026.12"))
                .andExpect(jsonPath("$.result.aliasCount").value(nullValue()))
                .andExpect(jsonPath("$.result.changeId").isNotEmpty());

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT name, client_id, domain_id, program_id, contract_start::text AS s, contract_end::text AS e "
                        + "FROM master.project WHERE project_id = ?", expected);
        assertThat(row).containsEntry("name", "ZM 보상 시스템 고도화").containsEntry("client_id", "CZM1")
                .containsEntry("program_id", "BZM1").containsEntry("s", "2026-01-01").containsEntry("e", "2026-12-31");

        Map<String, Object> log = jdbc.queryForMap("""
                SELECT entity, change, status, changed_by, changed_at IS NOT NULL AS changed,
                       after_value->>'project_id' AS after_code, after_value->>'name' AS after_name,
                       after_value->>'contract_start' AS after_start,
                       after_value->>'revision' AS after_revision, jsonb_exists(after_value, 'created_at') AS has_created
                  FROM master.change_log WHERE entity_key = ?
                """, expected);
        assertThat(log).containsEntry("entity", "project").containsEntry("change", "create")
                .containsEntry("status", "applied").containsEntry("changed_by", admin.getUserId())
                .containsEntry("changed", true).containsEntry("after_code", expected)
                .containsEntry("after_name", "ZM 보상 시스템 고도화").containsEntry("after_start", "2026-01-01")
                // DB가 채운 칸까지 넣은 행 그대로
                .containsEntry("after_revision", "1").containsEntry("has_created", true);

        // 마스터 목록에 바로 보임
        mockMvc.perform(get(API).param("type", "project").param("query", expected)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries[0].code").value(expected));
    }

    @Test
    void 고객사_기술_사업묶음을_추가한다() throws Exception {
        create("{\"type\": \"client\", \"name\": \"ZM 새 주식회사\", \"displayName\": \"ZM새고객\", \"domainId\": \"DZM1\", \"abbr\": \" \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.code").value(lastCode("client", "C")))
                .andExpect(jsonPath("$.result.name").value("ZM새고객"))
                .andExpect(jsonPath("$.result.category").value("ZM 도메인"))
                .andExpect(jsonPath("$.result.aliasCount").value(0));
        // 공백뿐인 선택 칸은 null로 저장
        assertThat(jdbc.queryForObject("SELECT abbr FROM master.client WHERE name = 'ZM 새 주식회사'", String.class)).isNull();

        // 앞뒤 공백을 빼면 칸 길이(약어 30자)에 들어가는 값은 받음
        create("{\"type\": \"client\", \"name\": \"ZM 약어 주식회사\", \"displayName\": \"ZM약어\", \"domainId\": \"DZM1\", "
                + "\"abbr\": \"" + "Z".repeat(30) + " \"}")
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT abbr FROM master.client WHERE name = 'ZM 약어 주식회사'", String.class))
                .isEqualTo("Z".repeat(30));

        // 그 종류에 없는 칸은 형식이 틀려도 무시 (tech에 날짜)
        create("{\"type\": \"tech\", \"name\": \"ZM Cloud\", \"category\": \"ZM 분류\", \"contractStart\": \"미정\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.code").value(lastCode("tech", "S")))
                .andExpect(jsonPath("$.result.category").value("ZM 분류"));

        create("""
                {"type":"program","name":"ZM 새 사업","clientId":"CZM1","programType":"단계형"}
                """)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.result.code").value(lastCode("program", "B")))
                .andExpect(jsonPath("$.result.category").value("ZM고객 · 단계형"));
        String code = lastCode("program", "B");
        assertThat(jdbc.queryForMap("""
                SELECT change, status, after_value->>'client_id' AS client, after_value->>'type' AS type
                  FROM master.change_log WHERE entity = 'program' AND entity_key = ?
                """, code)).containsEntry("change", "create").containsEntry("status", "applied")
                .containsEntry("client", "CZM1").containsEntry("type", "단계형");
        mockMvc.perform(get(API).param("type", "program").param("query", code)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.entries[0].code").value(code))
                .andExpect(jsonPath("$.result.entries[0].name").value("ZM 새 사업"));
    }

    @Test
    void 같은_이름이나_활성_별칭이_있으면_겹친_마스터를_알려_주고_막는다() throws Exception {
        // 대소문자·앞뒤 공백·연속 공백만 다른 이름
        create("{\"type\": \"tech\", \"name\": \"  zm   BOOT \", \"category\": \"ZM 분류\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value("MASTER4091"))
                .andExpect(jsonPath("$.result.type").value("tech"))
                .andExpect(jsonPath("$.result.code").value("SZM1"))
                .andExpect(jsonPath("$.result.name").value("ZM Boot"))
                .andExpect(jsonPath("$.result.matchedBy").value("name"));

        // 고객사는 정식 이름·표시 이름을 서로 맞춰 봄
        create("{\"type\": \"client\", \"name\": \"zm고객\", \"displayName\": \"다른 이름\", \"domainId\": \"DZM1\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value("CZM1"))
                .andExpect(jsonPath("$.result.name").value("ZM고객"));

        // 약어도 이름 칸: 새 약어가 기존 표시 이름과, 새 표시 이름이 기존 약어와 겹치면 막음
        create("{\"type\": \"client\", \"name\": \"ZM 다른 주식회사\", \"displayName\": \"ZM다른\", \"domainId\": \"DZM1\", \"abbr\": \"zm고객\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value("CZM1"));
        create("{\"type\": \"client\", \"name\": \"ZM 다른 주식회사\", \"displayName\": \"zmc\", \"domainId\": \"DZM1\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value("CZM1"));

        create("""
                {"type":"program","name":"ZM 사업 묶음","clientId":"CZM1","programType":"일반"}
                """).andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value("BZM1"));
        create("""
                {"type":"program","name":"ZM Boot","clientId":"CZM1","programType":"일반"}
                """).andExpect(status().isCreated());

        // 사업 묶음은 같은 고객사 안에서만 이름을 비교함: 다른 고객사의 같은 이름은 별개 사업
        jdbc.update("""
                INSERT INTO master.client (client_id, name, display_name, abbr, domain_id)
                VALUES ('CZM2', 'ZM 두번째 주식회사', 'ZM두번째', 'ZM2', 'DZM1')
                """);
        create("""
                {"type":"program","name":" zm  사업 묶음 ","clientId":"CZM2","programType":"대형"}
                """).andExpect(status().isCreated());
        create("""
                {"type":"program","name":"ZM 사업 묶음","clientId":"CZM2","programType":"일반"}
                """).andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value(lastCode("program", "B")));
        create("""
                {"type":"program","name":"ZM 사업 묶음","clientId":"CZM1","programType":"일반"}
                """).andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value("BZM1"));

        // 활성 별칭과 같은 표기는 막고, 끈 별칭(최신 revision inactive)은 괜찮음
        alias("tech", "zm spring", "SZM1", "active", 1);
        UUID retired = alias("tech", "zm legacy", "SZM1", "active", 1);
        aliasRevision(retired, "tech", "zm legacy", "SZM1", "inactive", 2);

        create("{\"type\": \"tech\", \"name\": \"ZM  Spring\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.result.code").value("SZM1"))
                .andExpect(jsonPath("$.result.name").value("ZM Boot"))
                .andExpect(jsonPath("$.result.matchedBy").value("alias"));
        create("{\"type\": \"tech\", \"name\": \"ZM Legacy\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isCreated());

        // 막힌 요청은 아무것도 안 남김
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM master.tech WHERE lower(name) LIKE 'zm%boot%'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void 잘못된_종류와_칸과_없는_참조는_거절한다() throws Exception {
        // 추가할 수 없는 종류
        create("{\"type\": \"domain\", \"name\": \"ZM 도메인2\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"))
                .andExpect(jsonPath("$.result").value(nullValue()));
        // 필수 칸 없음, 공백뿐인 이름, 종료일이 시작일보다 앞, 칸 길이 초과(사업 묶음 이름 300자), NUL
        create("{\"type\": \"tech\", \"name\": \"ZM 분류 없음\"}").andExpect(status().isBadRequest());
        create("{\"type\": \"tech\", \"name\": \"   \", \"category\": \"ZM 분류\"}").andExpect(status().isBadRequest());
        create("""
                {"type": "project", "name": "ZM 거꾸로", "clientId": "CZM1", "domainId": "DZM1",
                 "contractStart": "2026-12-31", "contractEnd": "2026-01-01"}
                """).andExpect(status().isBadRequest());
        create("""
                {"type":"role","name":"ZM 역할","roleGroup":"관리"}
                """).andExpect(status().isBadRequest());
        create("""
                {"type":"program","name":"ZM 유형 오류","clientId":"CZM1","programType":"기타"}
                """).andExpect(status().isBadRequest());
        create("""
                {"type":"program","name":"ZM 고객사 누락","programType":"일반"}
                """).andExpect(status().isBadRequest());
        create("""
                {"type":"program","name":"ZM 긴 이름","clientId":"CZM1","programType":"일반"}
                """.replace("ZM 긴 이름", "가".repeat(301))).andExpect(status().isBadRequest());
        create("{\"type\": \"tech\", \"name\": \"ZM\\u0000NUL\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isBadRequest());
        // 짝 없는 서로게이트는 UTF-8로 저장하면 ?로 바뀌어서 거절
        create("{\"type\": \"tech\", \"name\": \"ZM\\uD800\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isBadRequest());
        // 긴 결합 문자는 NFC 정규화 전에 거절 (기술 이름 100자 × 4 초과)
        create("{\"type\": \"tech\", \"name\": \"ZM" + "\u0301\u0323".repeat(30_000) + "\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isBadRequest());
        // 정상 이모지(서로게이트 쌍)는 받음
        create("{\"type\": \"tech\", \"name\": \"ZM 🚀\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isCreated());
        // 앞뒤 공백이 길어도 빼고 나서 한도 안이면 받음
        create("{\"type\": \"tech\", \"name\": \"" + " ".repeat(5_000) + "ZM 긴 공백" + " ".repeat(5_000) + "\", \"category\": \"ZM 분류\"}")
                .andExpect(status().isCreated());
        create("{\"type\": \"project\", \"name\": \"ZM 날짜\", \"clientId\": \"CZM1\", \"domainId\": \"DZM1\", "
                + "\"contractStart\": \"2026-13-01\", \"contractEnd\": \"2026-12-31\"}")
                .andExpect(status().isBadRequest());
        // 확장 연도(LocalDate는 받지만 PostgreSQL date 범위 밖), 0년
        for (String date : java.util.List.of("+6000000-01-01", "0000-01-01")) {
            create("{\"type\": \"project\", \"name\": \"ZM 날짜 범위\", \"clientId\": \"CZM1\", \"domainId\": \"DZM1\", "
                    + "\"contractStart\": \"" + date + "\", \"contractEnd\": \"" + date + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON400"));
        }

        // 없는 고객사·도메인·사업 묶음
        create("""
                {"type": "project", "name": "ZM 없는 고객사", "clientId": "C9999X", "domainId": "DZM1",
                 "contractStart": "2026-01-01", "contractEnd": "2026-12-31"}
                """)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MASTER4041"));
        create("""
                {"type": "project", "name": "ZM 없는 묶음", "clientId": "CZM1", "domainId": "DZM1", "programId": "B9999X",
                 "contractStart": "2026-01-01", "contractEnd": "2026-12-31"}
                """)
                .andExpect(status().isNotFound());
        create("{\"type\": \"client\", \"name\": \"ZM 없는 도메인\", \"displayName\": \"ZM없는\", \"domainId\": \"D9999X\"}")
                .andExpect(status().isNotFound());
    }

    @Test
    void 프로젝트_생성_시_같은_고객사의_사업묶음만_연결할_수_있다() throws Exception {
        jdbc.update("""
                INSERT INTO master.client (client_id, name, display_name, abbr, domain_id)
                VALUES ('CZM2', 'ZM 두번째 주식회사', 'ZM두번째', 'ZM2', 'DZM1')
                """);
        create("""
                {"type":"program","name":"ZM 사업 묶음","clientId":"CZM2","programType":"일반"}
                """).andExpect(status().isCreated());
        String client2Program = lastCode("program", "B");

        // 같은 고객사의 사업 묶음은 201
        create("""
                {"type":"project","name":"ZM 고객1 프로젝트","clientId":"CZM1","domainId":"DZM1",
                 "programId":"BZM1","contractStart":"2026-01-01","contractEnd":"2026-12-31"}
                """).andExpect(status().isCreated());
        create("""
                {"type":"project","name":"ZM 고객2 프로젝트","clientId":"CZM2","domainId":"DZM1",
                 "programId":"%s","contractStart":"2026-01-01","contractEnd":"2026-12-31"}
                """.formatted(client2Program)).andExpect(status().isCreated());

        // 다른 고객사의 동명 사업 묶음 코드는 404 MASTER4041
        create("""
                {"type":"project","name":"ZM 잘못된 묶음1","clientId":"CZM1","domainId":"DZM1",
                 "programId":"%s","contractStart":"2026-01-01","contractEnd":"2026-12-31"}
                """.formatted(client2Program))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MASTER4041"));
        create("""
                {"type":"project","name":"ZM 잘못된 묶음2","clientId":"CZM2","domainId":"DZM1",
                 "programId":"BZM1","contractStart":"2026-01-01","contractEnd":"2026-12-31"}
                """)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MASTER4041"));
    }

    private ResultActions create(String body) throws Exception {
        return mockMvc.perform(post(API).header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** 지금 DB 기준 다음 코드 (서비스와 같은 규칙) */
    private String nextCode(String table, String prefix) {
        Long max = jdbc.queryForObject(
                "SELECT MAX(CAST(substring(%1$s_id FROM 2) AS bigint)) FROM master.%1$s WHERE %1$s_id ~ ?".formatted(table),
                Long.class, "^" + prefix + "[0-9]{1,9}$");
        return prefix + "%04d".formatted((max == null ? 0 : max) + 1);
    }

    /** 방금 추가가 받은 코드 = 추가 뒤 가장 큰 번호 (andExpect 인자는 요청이 끝난 뒤 계산됨) */
    private String lastCode(String table, String prefix) {
        Long max = jdbc.queryForObject(
                "SELECT MAX(CAST(substring(%1$s_id FROM 2) AS bigint)) FROM master.%1$s WHERE %1$s_id ~ ?".formatted(table),
                Long.class, "^" + prefix + "[0-9]{1,9}$");
        return prefix + "%04d".formatted(max);
    }

    private UUID alias(String type, String key, String code, String status, long revision) {
        UUID ruleId = jdbc.queryForObject("INSERT INTO dictionary.rule DEFAULT VALUES RETURNING rule_id", UUID.class);
        aliasRevision(ruleId, type, key, code, status, revision);
        return ruleId;
    }

    private void aliasRevision(UUID ruleId, String type, String key, String code, String status, long revision) {
        jdbc.update("""
                INSERT INTO dictionary.rule_version (rule_id, revision, entity_type, alias_key, %s_id, origin, status)
                VALUES (?, ?, ?, ?, ?, 'user2', ?)
                """.formatted(type), ruleId, revision, type, key, code, status);
    }
}
