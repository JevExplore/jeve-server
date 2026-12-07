package com.jevexplore.server.domain.review.controller;

import com.jayway.jsonpath.JsonPath;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 정규화 서버 대신 JDK HttpServer로 가짜 서버를 띄워서 확인 (#55) */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ReviewControllerTest {

    private static final String INTERNAL_TOKEN = "test-internal-token";
    private static final FakeServer server = FakeServer.start();

    /** jeve-jev review_response 모양 */
    private static final String CARD = """
            {"task_id": 7, "person_id": "V0067", "row_id": "V0067-009", "source_revision": 2,
             "decision_revision": 3, "branch": "client_project", "status": "open",
             "card": {"raw_value": "SKB 고객센터", "candidates": [{"project_id": "P0505", "probability": 0.62}]},
             "last_decision": null}
            """;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("app.normalization-api.base-url", server::baseUrl);
        registry.add("app.normalization-api.internal-token", () -> INTERNAL_TOKEN);
        registry.add("app.normalization-api.read-timeout", () -> "1s");
    }

    @AfterAll
    static void stopServer() {
        server.stop();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.jevexplore.server.domain.review.repository.PersonNameRepository personNameRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private com.jevexplore.server.domain.review.repository.ActorNameRepository actorNameRepository;

    private AppUser admin;
    private String adminToken;
    private String userToken;

    @BeforeEach
    void setUp() {
        admin = appUserRepository.save(AppUser.create("review-test-admin", "unused", "검토 테스트", UserRole.ADMIN));
        AppUser user = appUserRepository.save(AppUser.create("review-test-user", "unused", "검색 사용자", UserRole.USER));
        adminToken = jwtProvider.createAccessToken(admin.getUserId(), "ADMIN", admin.getRefreshVersion());
        userToken = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());
        server.reset();
    }

    @Test
    void USER는_검토_API를_못_쓴다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reviews").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        assertThat(server.lastPath).isNull();
    }

    @Test
    void 목록은_쿼리를_넘기고_안쪽_키까지_camelCase로_감싼다() throws Exception {
        server.respond(200, "[" + CARD + "]");

        mockMvc.perform(get("/api/v1/admin/reviews").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.reviews[0].taskId").value(7))
                .andExpect(jsonPath("$.result.reviews[0].decisionRevision").value(3))
                .andExpect(jsonPath("$.result.reviews[0].card.rawValue").value("SKB 고객센터"))
                .andExpect(jsonPath("$.result.reviews[0].card.candidates[0].projectId").value("P0505"))
                .andExpect(jsonPath("$.result.reviews[0].lastDecision").doesNotExist());

        assertThat(server.lastMethod).isEqualTo("GET");
        assertThat(server.lastPath).isEqualTo("/reviews");
        assertThat(server.lastQuery.split("&")).contains("status=open", "limit=50", "offset=0");
        assertThat(server.lastQuery).doesNotContain("person_id");
        assertThat(server.lastInternalToken).isEqualTo(INTERNAL_TOKEN);
    }

    @Test
    void 목록_전체_건수_헤더를_totalCount로_내려주고_없거나_잘못되면_null() throws Exception {
        // limit=1로 1건만 받아도 X-Total-Count 전체 건수를 그대로 내려줌 (#109)
        server.respond(200, "[" + CARD + "]", "37");
        mockMvc.perform(get("/api/v1/admin/reviews?status=open&limit=1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.reviews.length()").value(1))
                .andExpect(jsonPath("$.result.totalCount").value(37));

        // 헤더가 없으면(구버전 정규화 서버) null
        server.respond(200, "[" + CARD + "]");
        mockMvc.perform(get("/api/v1/admin/reviews?limit=1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.reviews.length()").value(1))
                .andExpect(jsonPath("$.result.totalCount").value(org.hamcrest.Matchers.nullValue()));

        // 음수·숫자가 아닌 헤더도 실패하지 않고 null
        server.respond(200, "[]", "-5");
        mockMvc.perform(get("/api/v1/admin/reviews?limit=1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.totalCount").value(org.hamcrest.Matchers.nullValue()));

        server.respond(200, "[]", "not-a-number");
        mockMvc.perform(get("/api/v1/admin/reviews?limit=1")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.totalCount").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 카드마다_사람_이름을_붙이고_없는_사람은_null() throws Exception {
        // 로컬 DB에 이미 있는 사람과 안 겹치게 실행마다 새 ID (person_id varchar(10))
        String suffix = UUID.randomUUID().toString().substring(0, 7);
        String knownId = "TK" + suffix;
        String missingId = "TM" + suffix;
        jdbcTemplate.update("""
                INSERT INTO identity.person (person_id, person_name, start_year, ax_start_year)
                VALUES (?, '테스트 이름', DATE '2010-01-01', DATE '2015-01-01')
                """, knownId);
        String knownCard = CARD.replace("V0067", knownId);
        server.respond(200, "[" + knownCard + ", " + CARD.replace("V0067", missingId) + "]");

        mockMvc.perform(get("/api/v1/admin/reviews").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.reviews[0].personName").value("테스트 이름"))
                .andExpect(jsonPath("$.result.reviews[1].personId").value(missingId))
                .andExpect(jsonPath("$.result.reviews[1].personName").value(org.hamcrest.Matchers.nullValue()));

        server.respond(200, knownCard);
        open().andExpect(status().isOk()).andExpect(jsonPath("$.result.personName").value("테스트 이름"));

        // 결정 응답은 이름을 조회하지 않음 (저장 뒤 응답을 늦추지 않게)
        server.respond(200, knownCard);
        decide("{\"action\": \"approve\", \"decisionRevision\": 3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.personName").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void 이름_조회가_실패해도_카드는_주고_이름만_null() throws Exception {
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"))
                .when(personNameRepository).findNames(org.mockito.ArgumentMatchers.any());
        server.respond(200, CARD);

        open().andExpect(status().isOk())
                .andExpect(jsonPath("$.result.taskId").value(7))
                .andExpect(jsonPath("$.result.personName").value(org.hamcrest.Matchers.nullValue()));
        org.mockito.Mockito.reset(personNameRepository);
    }

    @Test
    void 결정_응답은_이름을_조회하지_않는다() throws Exception {
        org.mockito.Mockito.clearInvocations(personNameRepository, actorNameRepository);
        server.respond(200, cardWithDecision(admin.getUserId().toString()));

        decide("{\"action\": \"approve\", \"decisionRevision\": 3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.personName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.result.lastDecision.actorName").value(org.hamcrest.Matchers.nullValue()));
        org.mockito.Mockito.verify(personNameRepository, org.mockito.Mockito.never())
                .findNames(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verify(actorNameRepository, org.mockito.Mockito.never())
                .findNames(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void 마지막_결정에_보낸_사람_이름을_한_번에_붙이고_막힌_계정도_보인다() throws Exception {
        AppUser inactiveAdmin = AppUser.create("review-test-inactive", "unused", "비활성 관리자", UserRole.ADMIN);
        inactiveAdmin.deactivate();
        inactiveAdmin = appUserRepository.saveAndFlush(inactiveAdmin);
        UUID missingActorId = UUID.randomUUID();

        String cards = "["
                + cardWithDecision(admin.getUserId().toString()) + ","
                + cardWithDecision(inactiveAdmin.getUserId().toString()) + ","
                + cardWithDecision(missingActorId.toString()) + ","
                + cardWithDecision("system") + ","
                + CARD
                + "]";
        org.mockito.Mockito.clearInvocations(actorNameRepository);
        server.respond(200, cards);

        mockMvc.perform(get("/api/v1/admin/reviews").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.reviews[0].lastDecision.actorName").value("검토 테스트"))
                .andExpect(jsonPath("$.result.reviews[1].lastDecision.actorName").value("비활성 관리자"))
                .andExpect(jsonPath("$.result.reviews[2].lastDecision.actorName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.result.reviews[3].lastDecision.actorName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.result.reviews[4].lastDecision").doesNotExist());

        // 목록 여러 장이어도 auth.app_user 조회는 한 번만
        org.mockito.Mockito.verify(actorNameRepository, org.mockito.Mockito.times(1))
                .findNames(org.mockito.ArgumentMatchers.any());

        // 카드 열기 응답에도 actorName
        server.respond(200, cardWithDecision(inactiveAdmin.getUserId().toString()));
        open().andExpect(status().isOk())
                .andExpect(jsonPath("$.result.lastDecision.actorName").value("비활성 관리자"));
    }

    @Test
    void 보낸_사람_이름_조회가_실패해도_카드는_주고_actorName만_null() throws Exception {
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataAccessResourceFailureException("db down"))
                .when(actorNameRepository).findNames(org.mockito.ArgumentMatchers.any());
        server.respond(200, cardWithDecision(admin.getUserId().toString()));

        open().andExpect(status().isOk())
                .andExpect(jsonPath("$.result.taskId").value(7))
                .andExpect(jsonPath("$.result.lastDecision.actor").value(admin.getUserId().toString()))
                .andExpect(jsonPath("$.result.lastDecision.actorName").value(org.hamcrest.Matchers.nullValue()));
        org.mockito.Mockito.reset(actorNameRepository);
    }

    private static String cardWithDecision(String actor) {
        return CARD.replace("\"last_decision\": null",
                "\"last_decision\": {\"actor\": \"" + actor + "\", \"note\": \"확인 요청\"}");
    }

    @Test
    void 목록이_비면_빈_배열() throws Exception {
        server.respond(200, "[]");
        mockMvc.perform(get("/api/v1/admin/reviews").param("personId", "V0067")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.reviews").isEmpty());
        assertThat(server.lastQuery.split("&")).contains("person_id=V0067");
    }

    @Test
    void 목록에_빈_카드가_있으면_502() throws Exception {
        server.respond(200, "[null]");
        mockMvc.perform(get("/api/v1/admin/reviews").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("REVIEW5021"));

        server.respond(200, "[{}]");
        mockMvc.perform(get("/api/v1/admin/reviews").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadGateway());

        // 열기, 결정도 task_id, decision_revision이 없으면 502
        server.respond(200, "{}");
        open().andExpect(status().isBadGateway()).andExpect(jsonPath("$.code").value("REVIEW5021"));
        decide("{\"action\": \"approve\", \"decisionRevision\": 3}").andExpect(status().isBadGateway());

        // 결정 요청에 다시 못 쓰는 값 (0, 소수)
        server.respond(200, "{\"task_id\": 7, \"decision_revision\": 0}");
        open().andExpect(status().isBadGateway());
        server.respond(200, "{\"task_id\": 7.5, \"decision_revision\": 3}");
        open().andExpect(status().isBadGateway());
    }

    @Test
    void 목록_status나_limit이_틀리면_정규화_서버를_안_부르고_400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/reviews").param("status", "all")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/reviews").param("limit", "500")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        assertThat(server.lastPath).isNull();
    }

    @Test
    void 카드_열기는_snake_case로_보내고_404_409를_바꾼다() throws Exception {
        server.respond(200, CARD);
        open().andExpect(status().isOk()).andExpect(jsonPath("$.result.rowId").value("V0067-009"));
        assertThat(server.lastBody)
                .contains("\"row_id\":\"V0067-009\"").contains("\"source_revision\":2")
                .contains("\"branch\":\"client_project\"");

        server.respond(404, "{\"detail\": \"원천 이력을 찾을 수 없습니다.\"}");
        open().andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("REVIEW4041"));

        server.respond(409, "{\"detail\": \"원천 이력이 수정됐습니다.\"}");
        open().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW4091"));
    }

    @Test
    void 결정의_actor는_본문이_아니라_로그인한_관리자() throws Exception {
        server.respond(200, CARD);

        decide("""
                {"action": "approve", "decisionRevision": 3, "projectId": "P0505", "actor": "someone-else",
                 "registerAlias": true, "aliases": [{"text": "SKB 고객센터", "itemId": "i-1"}]}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.taskId").value(7));

        assertThat(server.lastPath).isEqualTo("/reviews/7/decision");
        assertThat(server.lastBody)
                .contains("\"actor\":\"" + admin.getUserId() + "\"")
                .doesNotContain("someone-else")
                .contains("\"decision_revision\":3")
                .contains("\"project_id\":\"P0505\"")
                .contains("\"register_alias\":true");
        // 필드 순서에 기대지 않게 파싱해서 봄
        List<Map<String, Object>> aliases = JsonPath.read(server.lastBody, "$.aliases");
        assertThat(aliases).containsExactly(Map.of("text", "SKB 고객센터", "item_id", "i-1"));
    }

    @Test
    void 결정의_선택_칸은_값이_있을_때만_보낸다() throws Exception {
        server.respond(200, CARD);
        decide("{\"action\": \"approve\", \"decisionRevision\": 3}").andExpect(status().isOk());
        assertThat(server.lastBody)
                .doesNotContain("note").doesNotContain("item_ids").doesNotContain("aliases")
                .doesNotContain("project_id").doesNotContain("pre_hire")
                .contains("\"register_alias\":false");
    }

    @Test
    void 결정_오류를_바꾼다() throws Exception {
        server.respond(409, "{\"detail\": \"이미 결정이 변경됐습니다.\"}");
        decide("{\"action\": \"approve\", \"decisionRevision\": 3}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVIEW4091"))
                // 정규화 서버 내부 문구는 화면에 안 내보냄
                .andExpect(jsonPath("$.message").value("검토 카드가 바뀌었습니다. 최신 카드를 다시 열어 주세요."));

        server.respond(409, "{\"detail\":{\"code\":\"ALIAS_CONFLICT\",\"message\":\"내부 표현\"}}");
        decide("{\"action\":\"approve\",\"decisionRevision\":3,\"registerAlias\":true}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REVIEW4092"))
                .andExpect(jsonPath("$.message").value("별칭을 등록할 수 없어요. 사전 추가를 해제한 뒤 승인해 주세요."));

        server.respond(422, "{\"detail\": \"수정 요청에는 작성자에게 전달할 note를 입력하세요.\"}");
        decide("{\"action\": \"changes_requested\", \"decisionRevision\": 3}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REVIEW4001"));

        server.respond(503, "");
        decide("{\"action\": \"approve\", \"decisionRevision\": 3}")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("REVIEW5021"));

        server.respond(200, "{\"task_id\": ");
        decide("{\"action\": \"approve\", \"decisionRevision\": 3}")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("REVIEW5021"));
    }

    @Test
    void 결정_입력이_틀리면_정규화_서버를_안_부르고_400() throws Exception {
        decide("{\"action\": \"delete\", \"decisionRevision\": 3}").andExpect(status().isBadRequest());
        decide("{\"action\": \"approve\"}").andExpect(status().isBadRequest());
        decide("{\"action\": \"approve\", \"decisionRevision\": 3, \"aliases\": [{\"text\": \"\"}]}")
                .andExpect(status().isBadRequest());
        decide("{\"action\": \"approve\", \"decisionRevision\": 3, \"aliases\": [null]}")
                .andExpect(status().isBadRequest());
        decide("{\"action\": \"approve\", \"decisionRevision\": 3, \"projectId\": \"\"}")
                .andExpect(status().isBadRequest());
        decide("{\"action\": \"approve\", \"decisionRevision\": 3, \"clientId\": \" \"}")
                .andExpect(status().isBadRequest());
        decide("{\"action\": \"approve\", \"decisionRevision\": 3, \"itemIds\": [null]}")
                .andExpect(status().isBadRequest());
        assertThat(server.lastPath).isNull();
    }

    // ---- 관리자 홈 요약·처리 내역 중계 (#125) ----

    @Test
    void 관리자_홈_요약은_ADMIN만_호출하고_camelCase로_중계한다() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dashboard/summary").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());
        assertThat(server.lastPath).isNull();

        server.respond(200, """
                {"timezone": "Asia/Seoul",
                 "rows": {"total": 20, "in_progress": 1, "auto": 10, "reviewed": 5, "pending": 4},
                 "pending_by_branch": {"client_project": 1, "tech": 2, "role": 1},
                 "confidence_bands": {"high": 1, "medium": 2, "low": 1},
                 "oldest_waiting_days": 3,
                 "daily_approvals": [{"date": "2026-12-01", "approved": 2}],
                 "repeated_notations": [{"branch": "role", "text": "영문 약칭 확인", "count": 4}]}
                """);

        mockMvc.perform(get("/api/v1/admin/dashboard/summary?top=5")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.rows.inProgress").value(1))
                .andExpect(jsonPath("$.result.pendingByBranch.clientProject").value(1))
                .andExpect(jsonPath("$.result.oldestWaitingDays").value(3))
                .andExpect(jsonPath("$.result.repeatedNotations[0].text").value("영문 약칭 확인"));
        assertThat(server.lastPath).isEqualTo("/dashboard/summary");
        assertThat(server.lastQuery).isEqualTo("top=5");

        // 범위 밖 top=0은 400
        mockMvc.perform(get("/api/v1/admin/dashboard/summary?top=0")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 처리_내역은_personName과_actorName을_보강하고_커서를_전달한다() throws Exception {
        appUserRepository.flush();
        String knownId = "TC" + UUID.randomUUID().toString().substring(0, 7);
        jdbcTemplate.update("""
                INSERT INTO identity.person (person_id, person_name, start_year, ax_start_year)
                VALUES (?, '이력 대상자', DATE '2015-01-01', DATE '2020-01-01')
                """, knownId);

        server.respond(200, """
                {"changes": [
                   {"id": "review:1", "at": "2026-12-01T08:00:00+00:00", "branch": "role",
                    "source": "review", "action": "approve", "target": "개발 담당",
                    "results": [{"id": "R0003", "name": "개발자"}],
                    "actor": "%s", "row_id": "V9999-001", "person_id": "%s", "note": null,
                    "cursor": "2026-12-01T08:00:00+00:00|review:1"},
                   {"id": "dictionary:abc", "at": "2026-12-01T07:00:00+00:00", "branch": "tech",
                    "source": "dictionary", "action": "alias_add", "target": "오라클",
                    "results": [{"id": "S0070", "name": "Oracle"}],
                    "actor": "jev", "row_id": null, "person_id": null, "note": null,
                    "cursor": "2026-12-01T07:00:00+00:00|dictionary:abc"}
                 ],
                 "next_before": "2026-12-01T07:00:00+00:00|dictionary:abc"}
                """.formatted(admin.getUserId(), knownId));

        mockMvc.perform(get("/api/v1/admin/changes")
                        .param("limit", "20")
                        .param("before", "2026-12-01T09:00:00+00:00|review:9")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.changes[0].personName").value("이력 대상자"))
                .andExpect(jsonPath("$.result.changes[0].actorName").value("검토 테스트"))
                .andExpect(jsonPath("$.result.changes[1].personName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.result.changes[1].actorName").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.result.nextBefore").value("2026-12-01T07:00:00+00:00|dictionary:abc"));

        assertThat(server.lastPath).isEqualTo("/changes");
        assertThat(server.lastQuery.split("&"))
                .containsExactlyInAnyOrder("limit=20", "before=2026-12-01T09%3A00%3A00%2B00%3A00%7Creview%3A9");

        // before 미전달·공백만 전달 시 쿼리에서 생략
        server.respond(200, "{\"changes\": [], \"next_before\": null}");
        mockMvc.perform(get("/api/v1/admin/changes").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.changes").isEmpty());
        assertThat(server.lastQuery).isEqualTo("limit=50");

        mockMvc.perform(get("/api/v1/admin/changes")
                        .param("before", "   ")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        assertThat(server.lastQuery).isEqualTo("limit=50");

        // 업스트림 503 → 502 REVIEW5021
        server.respond(503, "");
        mockMvc.perform(get("/api/v1/admin/changes").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("REVIEW5021"));
    }

    @Test
    void 처리_내역_조건을_정규화_서버로_넘기고_counts를_그대로_준다() throws Exception {
        appUserRepository.flush();   // 처리자 이름 검색은 JDBC로 auth.app_user를 읽음
        server.respond(200, """
                {"changes": [], "next_before": null,
                 "counts": {"all": 3, "review": 1, "auto": 1, "dictionary": 1}}
                """);

        mockMvc.perform(get("/api/v1/admin/changes")
                        .param("source", "review", "dictionary")
                        .param("action", "approve")
                        .param("actor", "jev")
                        .param("since", "2026-12-03T00:00:00+09:00")
                        .param("q", "검토 테스트")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.counts.all").value(3))
                .andExpect(jsonPath("$.result.counts.dictionary").value(1));

        assertThat(server.lastPath).isEqualTo("/changes");
        // 처리자 이름 검색: 표시 이름이 맞은 계정 userId를 q_actor로 같이 보냄
        assertThat(server.lastQuery.split("&")).contains(
                "limit=50", "source=review", "source=dictionary", "action=approve", "actor=jev",
                "since=2026-12-03T00%3A00%3A00%2B09%3A00",
                "q=%EA%B2%80%ED%86%A0%20%ED%85%8C%EC%8A%A4%ED%8A%B8",
                "q_actor=" + admin.getUserId());

        // LIKE 특수문자는 글자로 봄: '%'로 모든 계정이 걸리지 않음
        mockMvc.perform(get("/api/v1/admin/changes").param("q", "%")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        assertThat(server.lastQuery).doesNotContain("q_actor=" + admin.getUserId());

        // 공백뿐인 q는 안 보냄
        mockMvc.perform(get("/api/v1/admin/changes").param("q", "   ")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        assertThat(server.lastQuery).isEqualTo("limit=50");

        // jeve-jev#87의 사업 묶음 처리 기록이 필터·코드·이름과 함께 클라이언트까지 전달된다.
        server.respond(200, """
                {"changes":[{"id":"master:1","source":"master","action":"master_create","branch":"client_project",
                             "at":"2026-12-07T00:00:00Z","target":"새 사업","results":[{"id":"B0001","name":"새 사업"}]}],
                 "next_before":null,"counts":{"all":1,"review":0,"auto":0,"dictionary":0,"master":1}}
                """);
        mockMvc.perform(get("/api/v1/admin/changes").param("source", "master").param("action", "master_create")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.counts.master").value(1))
                .andExpect(jsonPath("$.result.changes[0].results[0].id").value("B0001"))
                .andExpect(jsonPath("$.result.changes[0].results[0].name").value("새 사업"));
        assertThat(server.lastQuery.split("&")).contains("source=master", "action=master_create");

        // 정규화 서버가 아직 master를 모르면(배포 전) 422를 400 REVIEW4001로 바꿔 줌
        server.respond(422, "{\"detail\":\"지원하지 않는 출처\"}");
        mockMvc.perform(get("/api/v1/admin/changes").param("source", "master")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REVIEW4001"));

        // 모르는 출처, 시간 형식이 다른 since는 업스트림 호출 없이 400
        server.lastPath = null;
        mockMvc.perform(get("/api/v1/admin/changes").param("source", "program")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/changes").param("since", "어제")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        assertThat(server.lastPath).isNull();
    }

    @Test
    void 검토_목록_갈래와_확신도_조건을_넘긴다() throws Exception {
        server.respond(200, "[" + CARD + "]", "1");
        mockMvc.perform(get("/api/v1/admin/reviews")
                        .param("branch", "tech", "role")
                        .param("confidence", "low")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.totalCount").value(1));
        assertThat(server.lastQuery.split("&"))
                .contains("status=open", "branch=tech", "branch=role", "confidence=low");

        server.lastPath = null;
        mockMvc.perform(get("/api/v1/admin/reviews").param("confidence", "unknown")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/reviews").param("branch", "project")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        assertThat(server.lastPath).isNull();
    }

    @Test
    void 처리_내역_권한_검증과_비정상_응답은_거른다() throws Exception {
        // 일반 사용자는 403
        mockMvc.perform(get("/api/v1/admin/changes").header("Authorization", "Bearer " + userToken))
                .andExpect(status().isForbidden());

        // limit 경계(0, 201), before 100자 초과는 업스트림 호출 없이 400
        mockMvc.perform(get("/api/v1/admin/changes").param("limit", "0")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/changes").param("limit", "201")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/admin/changes").param("before", "a".repeat(101))
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        assertThat(server.lastPath).isNull();

        // changes 누락·비배열·비객체 항목은 502 REVIEW5021
        for (String badBody : List.of("{}", "{\"changes\": \"invalid\"}", "{\"changes\": [null]}")) {
            server.respond(200, badBody);
            mockMvc.perform(get("/api/v1/admin/changes").header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.code").value("REVIEW5021"));
        }
    }

    @Test
    void 처리_내역_이름_조회가_실패해도_목록은_주고_일괄_조회한다() throws Exception {
        String p1 = "CHANGE_ERR_" + UUID.randomUUID().toString().substring(0, 8);
        String p2 = "CHANGE_ERR_" + UUID.randomUUID().toString().substring(0, 8);
        server.respond(200, """
                {"changes": [
                  {"id": "review:1", "at": "2026-12-01T08:00:00+00:00", "branch": "tech",
                   "source": "review", "action": "approve", "target": "React",
                   "results": [], "actor": "%s", "row_id": "R1", "person_id": "%s", "note": null,
                   "cursor": "2026-12-01T08:00:00+00:00|review:1"},
                  {"id": "review:2", "at": "2026-12-01T07:00:00+00:00", "branch": "role",
                   "source": "review", "action": "approve", "target": "PM",
                   "results": [], "actor": "%s", "row_id": "R2", "person_id": "%s", "note": null,
                   "cursor": "2026-12-01T07:00:00+00:00|review:2"}
                ], "next_before": null}
                """.formatted(admin.getUserId(), p1, admin.getUserId(), p2));

        org.mockito.Mockito.reset(personNameRepository, actorNameRepository);
        org.mockito.Mockito.doThrow(new org.springframework.dao.QueryTimeoutException("timeout"))
                .when(personNameRepository).findNames(org.mockito.ArgumentMatchers.anyCollection());
        org.mockito.Mockito.doThrow(new org.springframework.dao.QueryTimeoutException("timeout"))
                .when(actorNameRepository).findNames(org.mockito.ArgumentMatchers.anyCollection());

        try {
            mockMvc.perform(get("/api/v1/admin/changes").header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.changes[0].personName").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.changes[0].actorName").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.changes[1].personName").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.result.changes[1].actorName").value(org.hamcrest.Matchers.nullValue()));

            org.mockito.Mockito.verify(personNameRepository, org.mockito.Mockito.times(1))
                    .findNames(org.mockito.ArgumentMatchers.anyCollection());
            org.mockito.Mockito.verify(actorNameRepository, org.mockito.Mockito.times(1))
                    .findNames(org.mockito.ArgumentMatchers.anyCollection());
        } finally {
            org.mockito.Mockito.reset(personNameRepository, actorNameRepository);
        }
    }

    private ResultActions open() throws Exception {
        return mockMvc.perform(post("/api/v1/admin/reviews")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rowId\": \"V0067-009\", \"sourceRevision\": 2, \"branch\": \"client_project\"}"));
    }

    private ResultActions decide(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/reviews/7/decision")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /** 다음 요청에 줄 응답을 정해 두고, 받은 요청을 기록함 */
    private static final class FakeServer {

        private final HttpServer httpServer;
        private volatile int status;
        private volatile String responseBody;
        private volatile String responseTotalCount;
        volatile String lastMethod;
        volatile String lastPath;
        volatile String lastQuery;
        volatile String lastBody;
        volatile String lastInternalToken;

        private FakeServer(HttpServer httpServer) {
            this.httpServer = httpServer;
        }

        static FakeServer start() {
            try {
                HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                FakeServer fake = new FakeServer(httpServer);
                httpServer.createContext("/", exchange -> {
                    fake.lastMethod = exchange.getRequestMethod();
                    fake.lastPath = exchange.getRequestURI().getPath();
                    fake.lastQuery = exchange.getRequestURI().getRawQuery();
                    fake.lastInternalToken = exchange.getRequestHeaders().getFirst("X-Internal-Token");
                    fake.lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    byte[] bytes = fake.responseBody.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    if (fake.responseTotalCount != null) {
                        exchange.getResponseHeaders().add("X-Total-Count", fake.responseTotalCount);
                    }
                    exchange.sendResponseHeaders(fake.status, bytes.length == 0 ? -1 : bytes.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(bytes);
                    }
                });
                httpServer.start();
                return fake;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        String baseUrl() {
            return "http://127.0.0.1:" + httpServer.getAddress().getPort();
        }

        void reset() {
            respond(200, "{}", null);
            lastMethod = null;
            lastPath = null;
            lastQuery = null;
            lastBody = null;
            lastInternalToken = null;
        }

        void respond(int status, String body) {
            respond(status, body, null);
        }

        void respond(int status, String body, String totalCount) {
            this.status = status;
            this.responseBody = body;
            this.responseTotalCount = totalCount;
        }

        void stop() {
            httpServer.stop(0);
        }
    }
}
