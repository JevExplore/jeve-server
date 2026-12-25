package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.QuestionHistoryRow;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.ResultQuery;
import com.jevexplore.server.global.security.JwtProvider;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 검색 에이전트 대신 JDK HttpServer로 가짜 에이전트를 띄워서 확인 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SearchControllerTest {

    private static final String INTERNAL_TOKEN = "test-internal-token";
    private static final FakeAgent agent = FakeAgent.start();

    @DynamicPropertySource
    static void agentProperties(DynamicPropertyRegistry registry) {
        registry.add("app.search-agent.base-url", agent::baseUrl);
        registry.add("app.search-agent.read-timeout", () -> "1s");
        registry.add("app.search-agent.internal-token", () -> INTERNAL_TOKEN);
    }

    @AfterAll
    static void stopAgent() {
        agent.stop();
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private QuestionHistoryRepository questionHistoryRepository;

    @Autowired
    private com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository sessionHistory;

    private AppUser user;
    private String token;

    @BeforeEach
    void setUp() {
        user = appUserRepository.saveAndFlush(AppUser.create("search-test-user", "unused-hash", "검색 테스트", UserRole.USER));
        token = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());
        agent.reset();
    }

    @Test
    void ready_응답을_camelCase로_바꿔서_공통_응답으로_감싼다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": ["'금융' 후보를 모두 넣었어요"],
                 "shape": {"type": "top_n", "by": "days", "n": 3}, "total": 1,
                 "rows": [{"person_id": "V0067", "person_name": "김민수", "value": 2140}]}
                """);

        askQuestion("""
                {"question": "금융 프로젝트를 가장 오래 한 사람 3명", "previousSessionId": null}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("COMMON200"))
                .andExpect(jsonPath("$.result.status").value("ready"))
                .andExpect(jsonPath("$.result.sessionId").value("s-1"))
                .andExpect(jsonPath("$.result.notes[0]").value("'금융' 후보를 모두 넣었어요"))
                .andExpect(jsonPath("$.result.shape.type").value("top_n"))
                .andExpect(jsonPath("$.result.total").value(1))
                .andExpect(jsonPath("$.result.rows[0].personId").value("V0067"))
                .andExpect(jsonPath("$.result.rows[0].value").value(2140))
                .andExpect(jsonPath("$.result.guide").doesNotExist())
                .andExpect(jsonPath("$.result.questions").doesNotExist());

        assertThat(agent.lastPath()).isEqualTo("/search/questions");
        assertThat(agent.lastInternalToken()).isEqualTo(INTERNAL_TOKEN);
        assertThat(agent.lastBody())
                .contains("\"question\":\"금융 프로젝트를 가장 오래 한 사람 3명\"")
                .contains("\"previous_session_id\":null")
                .contains("\"user_id\":\"" + user.getUserId() + "\"");
    }

    @Test
    void aggregate_결과가_없으면_value_null을_그대로_준다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": [],
                 "shape": {"type": "aggregate", "func": "avg", "field": "days"}, "total": 1,
                 "rows": [{"value": null, "people": 0}]}
                """);

        askQuestion("""
                {"question": "레디스 쓴 기간 평균"}
                """)
                .andExpect(jsonPath("$.result.notes").isEmpty())
                .andExpect(jsonPath("$.result.rows[0].value").value(nullValue()))
                .andExpect(jsonPath("$.result.rows[0].people").value(0));
    }

    @Test
    void Text2Cypher_table이면_columns도_rows_키와_같게_camelCase로_준다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": [],
                 "shape": {"type": "table", "kind": "person"},
                 "columns": ["person_id", "person_name", "project_name", "period_start"],
                 "rows": [{"person_id": "V0067", "person_name": "김민수", "project_name": "차세대 정보계 구축",
                           "period_start": "2025-03-01"}],
                 "total": 1}
                """);

        askQuestion("""
                {"question": "차세대 정보계 구축에 가장 먼저 들어간 사람"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.shape.type").value("table"))
                .andExpect(jsonPath("$.result.shape.kind").value("person"))
                .andExpect(jsonPath("$.result.columns[0]").value("personId"))
                .andExpect(jsonPath("$.result.columns[1]").value("personName"))
                .andExpect(jsonPath("$.result.columns[2]").value("projectName"))
                .andExpect(jsonPath("$.result.columns[3]").value("periodStart"))
                .andExpect(jsonPath("$.result.rows[0].personName").value("김민수"))
                .andExpect(jsonPath("$.result.rows[0].periodStart").value("2025-03-01"))
                .andExpect(jsonPath("$.result.total").value(1))
                // 기록이 붙은 응답(withHistoryId)에서도 columns가 남아 있는지
                .andExpect(jsonPath("$.result.historyId").isNotEmpty());
    }

    @Test
    void columns_이름이_바꾼_뒤_겹치면_그_표는_원래_이름으로_줘서_값을_둘_다_남긴다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": [],
                 "shape": {"type": "table", "kind": "person"},
                 "columns": ["person_id", "person_name", "project_count_2025", "project_count2025"],
                 "rows": [{"person_id": "V0067", "person_name": "김민수", "project_count_2025": 3,
                           "project_count2025": 7, "signals": {"model_a": 0.3, "modelA": 0.7}}],
                 "total": 1}
                """);

        askQuestion("""
                {"question": "2025년 프로젝트 수 비교"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.columns[0]").value("person_id"))
                .andExpect(jsonPath("$.result.columns[2]").value("project_count_2025"))
                .andExpect(jsonPath("$.result.columns[3]").value("project_count2025"))
                .andExpect(jsonPath("$.result.rows[0].person_name").value("김민수"))
                .andExpect(jsonPath("$.result.rows[0].project_count_2025").value(3))
                .andExpect(jsonPath("$.result.rows[0].project_count2025").value(7))
                .andExpect(jsonPath("$.result.rows[0].signals.model_a").value(0.3))
                .andExpect(jsonPath("$.result.rows[0].signals.modelA").value(0.7));
    }

    @Test
    void Text2Cypher_value는_columns_그대로_주고_total이_null이면_칸을_뺀다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": [],
                 "shape": {"type": "value"}, "columns": ["count"], "rows": [{"count": 12}], "total": null}
                """);

        askQuestion("""
                {"question": "2025년에 KEPLA에 들어간 사람은 몇 명"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.shape.type").value("value"))
                .andExpect(jsonPath("$.result.columns[0]").value("count"))
                .andExpect(jsonPath("$.result.rows[0].count").value(12))
                .andExpect(jsonPath("$.result.total").doesNotHaveJsonPath());
    }

    @Test
    void 조건_블록_답은_columns가_없다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": [], "shape": {"type": "find"}, "total": 0,
                 "rows": []}
                """);

        askQuestion("""
                {"question": "없는 조건"}
                """)
                .andExpect(jsonPath("$.result.columns").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.result.rows").isEmpty());
    }

    @Test
    void end면_사유와_guide만_준다() throws Exception {
        agent.respond(200, """
                {"status": "end", "reason": "no_data", "guide": "거주지 정보는 데이터에 없어요."}
                """);

        askQuestion("""
                {"question": "서울 사는 사람"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("end"))
                .andExpect(jsonPath("$.result.reason").value("no_data"))
                .andExpect(jsonPath("$.result.guide").value("거주지 정보는 데이터에 없어요."))
                .andExpect(jsonPath("$.result.conditions").doesNotExist())
                .andExpect(jsonPath("$.result.notFound").doesNotExist())
                .andExpect(jsonPath("$.result.sessionId").doesNotExist())
                .andExpect(jsonPath("$.result.rows").doesNotExist());
    }

    @Test
    void end에_not_found가_오면_notFound로_전달하고_기록은_남기지_않는다() throws Exception {
        agent.respond(200, """
                {
                  "status": "end",
                  "guide": "'LG전자'와 '몽고'를 찾지 못해 검색할 수 없어요.",
                  "not_found": [
                    {"field": "client", "text": "LG전자", "spans": [{"start": 0, "end": 4}]},
                    {"field": "tech", "text": "몽고", "spans": [{"start": 12, "end": 14}]}
                  ]
                }
                """);

        askQuestion("""
                {"question": "LG전자 프로젝트에서 몽고 쓴 사람"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("end"))
                .andExpect(jsonPath("$.result.guide").value("'LG전자'와 '몽고'를 찾지 못해 검색할 수 없어요."))
                .andExpect(jsonPath("$.result.notFound.length()").value(2))
                .andExpect(jsonPath("$.result.notFound[0].field").value("client"))
                .andExpect(jsonPath("$.result.notFound[0].text").value("LG전자"))
                .andExpect(jsonPath("$.result.notFound[0].spans[0].start").value(0))
                .andExpect(jsonPath("$.result.notFound[0].spans[0].end").value(4))
                .andExpect(jsonPath("$.result.notFound[1].field").value("tech"))
                .andExpect(jsonPath("$.result.notFound[1].text").value("몽고"))
                .andExpect(jsonPath("$.result.historyId").doesNotExist());
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10)).isEmpty();
    }

    @Test
    void end의_빈_not_found_배열도_그대로_전달한다() throws Exception {
        agent.respond(200, """
                {"status": "end", "reason": null, "guide": "조건에 맞는 결과가 없어요.", "not_found": []}
                """);

        askQuestion("""
                {"question": "존재하지 않는 조건"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("end"))
                .andExpect(jsonPath("$.result.reason").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.result.notFound").isArray())
                .andExpect(jsonPath("$.result.notFound").isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "400, INVALID_PREVIOUS, 400, SEARCH4001",
            "404, SESSION_NOT_FOUND, 404, SEARCH4041",
            "502, UPSTREAM_FAILED, 502, SEARCH5021",
            "409, NOT_REPLAYABLE, 409, SEARCH4091",
            "409, PERIOD_UNAVAILABLE, 409, SEARCH4092",
            "500, CONFIG_MISSING, 500, COMMON500"
    })
    void 에이전트_오류_키를_SEARCH_코드로_바꾼다(int agentStatus, String errorKey, int expectedStatus,
                                       String expectedCode) throws Exception {
        agent.respond(agentStatus, "{\"error\": \"" + errorKey + "\"}");

        askQuestion("""
                {"question": "레디스 쓴 사람"}
                """)
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.isSuccess").value(false))
                .andExpect(jsonPath("$.code").value(expectedCode))
                .andExpect(jsonPath("$.result").value(nullValue()));
    }

    @Test
    void 에이전트_오류_본문이_JSON이_아니면_COMMON500() throws Exception {
        agent.respond(500, "<html><body>Internal Server Error</body></html>");

        askQuestion("""
                {"question": "레디스 쓴 사람"}
                """)
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON500"));
    }

    @Test
    void 에이전트가_시간_안에_응답하지_않으면_SEARCH5021() throws Exception {
        agent.respondAfter(2_000, 200, "{\"status\": \"end\", \"guide\": \"늦은 응답\"}");

        askQuestion("""
                {"question": "레디스 쓴 사람"}
                """)
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
    }

    @Test
    void 질문이_비어_있으면_에이전트를_부르지_않고_400() throws Exception {
        askQuestion("""
                {"question": " "}
                """)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"));

        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 토큰이_없으면_401() throws Exception {
        mockMvc.perform(post("/api/v1/search/questions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\": \"레디스 쓴 사람\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH4003"));
    }

    // ---- 명세 확장 (#53, docs/search-agent-api.md) ----

    @Test
    void ready의_people_evidence_context는_안쪽_키까지_camelCase로_바꾼다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": [], "shape": {"type": "find"}, "total": 1,
                 "rows": [{"person_id": "V0067", "person_name": "김민수"}],
                 "context": {"program": {"code": "B0012", "name": "KEPLA"}, "client": null,
                             "criteria": "program", "period": {"from": "2022-01", "to": "2026-06"}},
                 "people": [{"person_id": "V0067", "name": "김민수", "project_count": 30, "colleague_count": 75,
                             "roles": ["PM"], "phases": ["1차"], "skills": ["Java"], "years": 31}],
                 "evidence": {"nodes": [{"id": "P0768", "kind": "project", "name": "KEPLA 1차", "code": "P0768",
                                         "caption": "2022-01 ~ 2022-12"}],
                              "edges": [{"id": "V0067-PARTICIPATED_IN-P0768", "type": "PARTICIPATED_IN",
                                         "source": "V0067", "target": "P0768", "role": "PM"}]}}
                """);

        askQuestion("{\"question\": \"KEPLA 같이 한 사람\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.context.program.code").value("B0012"))
                .andExpect(jsonPath("$.result.context.client").value(nullValue()))
                .andExpect(jsonPath("$.result.people[0].personId").value("V0067"))
                .andExpect(jsonPath("$.result.people[0].projectCount").value(30))
                .andExpect(jsonPath("$.result.people[0].project_count").doesNotExist())
                .andExpect(jsonPath("$.result.evidence.edges[0].type").value("PARTICIPATED_IN"));
    }

    @Test
    void 노드_이웃은_user_id와_limit을_쿼리로_넘기고_응답_키를_바꾼다() throws Exception {
        agent.respond(200, """
                {"nodes": [{"id": "V0067", "kind": "person", "name": "김민수", "code": null, "caption": null}],
                 "edges": [], "truncated": false}
                """);

        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.nodes[0].kind").value("person"))
                .andExpect(jsonPath("$.result.truncated").value(false));

        assertThat(agent.lastMethod()).isEqualTo("GET");
        assertThat(agent.lastPath()).isEqualTo("/graph/nodes/V0067/neighbors");
        assertThat(agent.lastQuery()).contains("user_id=" + user.getUserId()).contains("limit=50");
        assertThat(agent.lastInternalToken()).isEqualTo(INTERNAL_TOKEN);
    }

    @Test
    void 노드_id_형식이나_limit이_틀리면_에이전트를_안_부르고_400() throws Exception {
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").param("limit", "0")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").param("limit", "201")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        // '.'은 경로로는 통과하고 id 규칙에서만 막힘 (';'는 Security 방화벽이 먼저 막아서 컨트롤러 검증을 못 봄)
        mockMvc.perform(get("/api/v1/graph/nodes/{id}/neighbors", "V.0067").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"));
        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 에이전트_NOT_FOUND는_404_SEARCH4042() throws Exception {
        agent.respond(404, "{\"error\": \"NOT_FOUND\"}");
        mockMvc.perform(get("/api/v1/graph/nodes/X9999/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEARCH4042"));
    }

    @Test
    void 에이전트_응답_본문이_비면_502() throws Exception {
        agent.respond(200, "");
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
    }

    @Test
    void 그래프에서_다시_묻기는_snake_case로_보내고_excluded가_없으면_빈_배열() throws Exception {
        agent.respond(200, """
                {"scope": "result", "notes": [],
                 "items": [{"person_id": "V0071", "label": "이성진 — React 보유", "in_result": true}],
                 "evidence": {"nodes": [], "edges": []}}
                """);

        mockMvc.perform(post("/api/v1/graph/query")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionId": "s-1", "question": "이 중 React를 써 본 사람", "resultPeople": ["V0067", "V0071"]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.scope").value("result"))
                .andExpect(jsonPath("$.result.items[0].personId").value("V0071"))
                .andExpect(jsonPath("$.result.items[0].inResult").value(true));

        assertThat(agent.lastPath()).isEqualTo("/graph/query");
        assertThat(agent.lastBody())
                .contains("\"session_id\":\"s-1\"")
                .contains("\"result_people\":[\"V0067\",\"V0071\"]")
                .contains("\"excluded\":[]")
                .contains("\"user_id\":\"" + user.getUserId() + "\"");
    }

    @Test
    void 세션_id에_중괄호가_있어도_그대로_넘긴다() throws Exception {
        agent.respond(200, "{\"person_id\": \"V0067\", \"history\": []}");
        mockMvc.perform(get("/api/v1/people/V0067").param("sessionId", "s-{1}")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        assertThat(agent.lastQuery().split("&")).contains("session_id=s-%7B1%7D");

        // 공백만 있는 세션 id도 그대로 넘김 (에이전트가 없는 세션으로 404)
        mockMvc.perform(get("/api/v1/people/V0067").param("sessionId", " ")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        assertThat(agent.lastQuery().split("&")).contains("session_id=%20");
    }

    @Test
    void 에이전트가_200에_잘린_JSON을_주면_SEARCH5021() throws Exception {
        agent.respond(200, "{\"nodes\": [");
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
    }

    @Test
    void 에이전트가_리다이렉트를_주면_SEARCH5021() throws Exception {
        agent.respond(307, "{\"nodes\": [], \"edges\": []}");
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
    }

    @Test
    void 프록시가_502_HTML_페이지를_주면_SEARCH5021() throws Exception {
        agent.respond(502, "<html><body>502 Bad Gateway</body></html>");
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
    }

    @Test
    void 에이전트가_본문_없이_502를_주면_SEARCH5021() throws Exception {
        agent.respond(502, "");
        mockMvc.perform(get("/api/v1/graph/nodes/V0067/neighbors").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
    }

    @Test
    void 다시_묻기의_사람_id도_같은_형식만_받는다() throws Exception {
        mockMvc.perform(post("/api/v1/graph/query")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\": \"s-1\", \"question\": \"q\", \"resultPeople\": [\"V/1\"]}"))
                .andExpect(status().isBadRequest());
        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 그래프에서_다시_묻기_입력이_비면_400() throws Exception {
        mockMvc.perform(post("/api/v1/graph/query")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\": \"s-1\", \"question\": \" \", \"resultPeople\": []}"))
                .andExpect(status().isBadRequest());
        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 인물_상세는_현재_부서와_RDS_이력_집계를_반환한다() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO identity.person (person_id, person_name, start_year, ax_start_year)
                VALUES ('TPHIG', '프로필 테스트', DATE '2010-01-01', DATE '2012-03-02')
                """);
        jdbcTemplate.update("""
                INSERT INTO final.person_profile (person_id, career_started_on, joined_company_on, has_source_profile)
                VALUES ('TPHIG', DATE '2010-01-01', DATE '2012-03-02', true)
                """);
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS jev_api");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS jev_api.profiles (person_id text PRIMARY KEY, context text NOT NULL)");
        jdbcTemplate.update("""
                INSERT INTO jev_api.profiles (person_id, context)
                VALUES ('TPHIG', ?)
                """, """
                {"career_history": [
                  {"team_name": "이전 운영팀", "start_date": "2020-01-01", "end_date": "2023-12-31"},
                  {"team_name": " 플랫폼개발팀 ", "start_date": "2024-01-01", "end_date": "현재"}
                ]}
                """);
        jdbcTemplate.update("""
                INSERT INTO master.tech (tech_id, name, category)
                SELECT 'THI' || num, '기술 ' || num, '테스트' FROM generate_series(1, 7) num
                """);
        jdbcTemplate.update("""
                INSERT INTO final.person_tech (person_id, tech_id, proficiency, project_count, declared, publish_revision)
                SELECT 'TPHIG', 'THI' || num, CASE WHEN num = 1 THEN '상' ELSE '중' END,
                       (ARRAY[2, 9, 9, 4, 6, 5, 0])[num], true, 1
                  FROM generate_series(1, 7) num
                """);
        jdbcTemplate.update("""
                INSERT INTO master.domain (domain_id, name)
                VALUES ('DHI1', '유통/물류/서비스'), ('DHI2', '공공')
                """);
        jdbcTemplate.update("""
                INSERT INTO master.client (client_id, name, display_name, domain_id)
                VALUES ('CHI1', '예시 고객사 1', '예시 고객사 1', 'DHI1'),
                       ('CHI2', '예시 고객사 2', '예시 고객사 2', 'DHI2')
                """);
        jdbcTemplate.update("""
                INSERT INTO master.project (project_id, name, client_id, domain_id, contract_start, contract_end)
                VALUES ('PHI1', '예시 프로젝트 1', 'CHI1', 'DHI1', DATE '2024-01-01', DATE '2024-06-30'),
                       ('PHI2', '예시 프로젝트 2', 'CHI1', 'DHI1', DATE '2024-07-01', DATE '2024-12-31'),
                       ('PHI3', '예시 프로젝트 3', 'CHI2', 'DHI2', DATE '2025-01-01', DATE '2025-06-30')
                """);
        jdbcTemplate.update("""
                INSERT INTO final.participation
                    (participation_id, person_id, pre_hire, project_id, client_id, domain_id,
                     duration_months, period_end_type, publish_revision)
                VALUES ('THI01', 'TPHIG', false, 'PHI1', 'CHI1', 'DHI1', 2, 'recorded', 1),
                       ('THI02', 'TPHIG', false, 'PHI1', 'CHI1', 'DHI1', 2, 'recorded', 1),
                       ('THI03', 'TPHIG', false, 'PHI2', 'CHI1', 'DHI1', 5, 'recorded', 1),
                       ('THI04', 'TPHIG', false, 'PHI3', 'CHI2', 'DHI2', 6, 'recorded', 1),
                       ('THI05', 'TPHIG', true, NULL, 'CHI2', 'DHI2', 5, 'recorded', 1),
                       ('THI06', 'TPHIG', false, 'PHI3', 'CHI2', 'DHI2', 2, 'recorded', 1),
                       ('THI07', 'TPHIG', false, 'PHI3', 'CHI2', 'DHI2', 2, 'recorded', 1)
                """);
        agent.respond(200, """
                {"person_id": "TPHIG", "skills": ["그래프의 전체 기술", "기술 7", "기술 1", "기술 2"],
                 "clients": [{"code": "CHI2", "name": "예시 고객사 2"}, {"code": "CHI1", "name": "예시 고객사 1"}],
                 "history": [{"code": "PHI1", "name": "예시 프로젝트 1"}]}
                """);
        String path = "/api/v1/people/TPHIG";

        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.axStartYear").value("2012-03-02"))
                .andExpect(jsonPath("$.result.currentTeam").value("플랫폼개발팀"))
                .andExpect(jsonPath("$.result.topUsedSkills").value(contains("기술 2", "기술 3", "기술 5", "기술 6", "기술 4")))
                .andExpect(jsonPath("$.result.primaryDomain.name").value("유통/물류/서비스"))
                .andExpect(jsonPath("$.result.primaryDomain.projectCount").value(2))
                .andExpect(jsonPath("$.result.skills").value(contains("기술 2", "기술 1", "기술 7", "그래프의 전체 기술")))
                .andExpect(jsonPath("$.result.clients[*].code").value(contains("CHI1", "CHI2")))
                .andExpect(jsonPath("$.result.history[0].name").value("예시 프로젝트 1"));

        jdbcTemplate.update("UPDATE jev_api.profiles SET context = ? WHERE person_id = 'TPHIG'", "{\"career_history\": {}}");
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.currentTeam").value(nullValue()))
                .andExpect(jsonPath("$.result.primaryDomain.projectCount").value(2));
    }

    @Test
    void 인물_이력은_있는_쿼리만_넘긴다() throws Exception {
        agent.respond(200, """
                {"person_id": "V0067", "clients": [], "skills": [], "reason": null,
                 "program_projects": [], "history": [{"code": "P0768", "source_name": "22년 KEPLA 1차"}]}
                """);

        mockMvc.perform(get("/api/v1/people/V0067").param("sessionId", "s-1").param("programCode", "B0012")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.programProjects").isArray())
                .andExpect(jsonPath("$.result.history[0].sourceName").value("22년 KEPLA 1차"));
        assertThat(agent.lastPath()).isEqualTo("/graph/people/V0067/projects");
        assertThat(agent.lastQuery()).contains("session_id=s-1").contains("program_code=B0012");

        mockMvc.perform(get("/api/v1/people/V0067").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        assertThat(agent.lastQuery()).doesNotContain("session_id").doesNotContain("program_code");

        // 명세 7절처럼 빈 값으로 보내도 안 보낸 것과 같음
        mockMvc.perform(get("/api/v1/people/V0067?sessionId=&programCode=").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        assertThat(agent.lastQuery()).doesNotContain("session_id").doesNotContain("program_code");
    }

    // ---- 질문 기록 (#81) ----

    @Test
    void ready면_새_질문_기록을_남기고_historyId와_결과_인원을_준다() throws Exception {
        agent.respond(200, ready("h-new-1", 3));

        String body = askQuestion("""
                {"question": "SOFA 사업 AWS 경험자", "previousSessionId": null}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.historyId").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        List<QuestionHistoryRow> rows = questionHistoryRepository.findVisible(user.getUserId(), 10);
        assertThat(rows).hasSize(1);
        assertThat(body).contains(rows.get(0).historyId().toString());
        assertThat(rows.get(0).question()).isEqualTo("SOFA 사업 AWS 경험자");
        assertThat(rows.get(0).resultCount()).isEqualTo(3);
        assertThat(rows.get(0).lastStep()).isEqualTo(1);
    }

    @Test
    void 이어_물으면_서버가_세션으로_같은_기록을_찾아_붙인다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, ready(first, 5));
        String historyId = historyIdOf(askQuestion("{\"question\": \"처음 질문\", \"previousSessionId\": null}"));

        agent.respond(200, ready(UUID.randomUUID().toString(), 2));
        askQuestion("{\"question\": \"이 중 PM\", \"previousSessionId\": \"" + first + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.historyId").value(historyId));

        List<QuestionHistoryRow> rows = questionHistoryRepository.findVisible(user.getUserId(), 10);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).question()).isEqualTo("처음 질문");
        assertThat(rows.get(0).lastStep()).isEqualTo(2);
        assertThat(rows.get(0).resultCount()).isEqualTo(2);
    }

    @Test
    void 결과가_0명이면_조건별_인원을_주고_하나를_빼면_같은_기록에_한_단계로_붙는다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 0, "rows": [],
                 "conditions": [{"key": "0.client", "label": "SKT", "total": 0}, {"key": "0.tech", "label": "Kafka", "total": 3}]}
                """.formatted(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"SKT에서 Kafka 쓴 사람\", \"previousSessionId\": null}")
                .andExpect(jsonPath("$.result.conditions", hasSize(2)))
                .andExpect(jsonPath("$.result.conditions[1].key").value("0.tech"))
                .andExpect(jsonPath("$.result.conditions[1].label").value("Kafka"))
                .andExpect(jsonPath("$.result.conditions[1].total").value(3))
                .andExpect(jsonPath("$.result.question").doesNotExist()));

        String second = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 3, "rows": [],
                 "conditions": [], "question": "Kafka 조건 빼기"}
                """.formatted(second));
        refine(first, "0.tech")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.question").value("Kafka 조건 빼기"))
                .andExpect(jsonPath("$.result.conditions").isEmpty())
                .andExpect(jsonPath("$.result.historyId").value(historyId));
        assertThat(agent.lastPath()).isEqualTo("/search/refine");
        assertThat(agent.lastBody())
                .contains("\"session_id\":\"" + first + "\"")
                .contains("\"remove\":\"0.tech\"")
                .contains("\"user_id\":\"" + user.getUserId() + "\"");

        QuestionHistoryRow row = questionHistoryRepository.findVisible(user.getUserId(), 10).get(0);
        assertThat(row.question()).isEqualTo("SKT에서 Kafka 쓴 사람");
        assertThat(row.lastStep()).isEqualTo(2);
        assertThat(row.resultCount()).isEqualTo(3);
        assertThat(sessionHistory.find(second, user.getUserId())).contains(new HistoryLink(UUID.fromString(historyId), 2));
    }

    @Test
    void 순서와_버튼을_그대로_주고_버튼으로_다시_검색하면_같은_기록에_붙는다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 1, "order": "recommended",
                 "rows": [{"person_id": "V0067", "person_name": "김민수", "reasons": ["PM 24개월"], "weak": null}],
                 "orders": [{"key": "default", "label": "추천순", "selected": true}, {"key": "name", "label": "이름순", "selected": false}],
                 "suggestions": [{"key": "tech:S0036", "label": "Java 써 본 사람", "total": 1}],
                 "conditions": [{"key": "0.wider", "label": "SKT", "broader": "통신", "total": 4}],
                 "near": [{"person_id": "V0001", "person_name": "이서연", "missing": "0.wider", "reasons": [], "weak": null, "busy": "투입 중"}]}
                """.formatted(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"SKT PM\", \"previousSessionId\": null}")
                .andExpect(jsonPath("$.result.order").value("recommended"))
                .andExpect(jsonPath("$.result.rows[0].reasons[0]").value("PM 24개월"))
                .andExpect(jsonPath("$.result.orders[1].key").value("name"))
                .andExpect(jsonPath("$.result.orders[0].selected").value(true))
                .andExpect(jsonPath("$.result.suggestions[0].total").value(1))
                .andExpect(jsonPath("$.result.conditions[0].broader").value("통신"))
                .andExpect(jsonPath("$.result.near[0].personId").value("V0001"))
                .andExpect(jsonPath("$.result.near[0].missing").value("0.wider")));

        for (String change : List.of("\"order\": \"name\"", "\"add\": \"tech:S0036\"")) {
            String next = UUID.randomUUID().toString();
            agent.respond(200, """
                    {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 1, "rows": [],
                     "question": "버튼으로 다시 보기"}
                    """.formatted(next));
            refineWith("{\"sessionId\": \"%s\", %s}".formatted(first, change))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.historyId").value(historyId));
            assertThat(agent.lastPath()).isEqualTo("/search/refine");
            assertThat(agent.lastBody()).contains(change.replace(": ", ":")).doesNotContain("remove");
            first = next;
        }
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10).get(0).lastStep()).isEqualTo(3);
    }

    @Test
    void 버튼은_하나만_보내야_한다() throws Exception {
        for (String change : List.of("", ", \"add\": \"free\", \"order\": \"name\"", ", \"remove\": \"0.tech\", \"add\": \"\"", ", \"order\": \" \"")) {
            refineWith("{\"sessionId\": \"s-1\"" + change + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON400"));
        }
        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 예시_질문을_준다() throws Exception {
        agent.respond(200, "{\"questions\": [\"PM 해 본 사람\", \"SKT 프로젝트에서 Java 써 본 사람\"]}");
        mockMvc.perform(get("/api/v1/search/examples").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.questions", hasSize(2)))
                .andExpect(jsonPath("$.result.questions[0]").value("PM 해 본 사람"));
        assertThat(agent.lastMethod()).isEqualTo("GET");
        assertThat(agent.lastPath()).isEqualTo("/search/examples");

        agent.respond(200, "{}");
        mockMvc.perform(get("/api/v1/search/examples").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.questions").isEmpty());
        mockMvc.perform(get("/api/v1/search/examples")).andExpect(status().isUnauthorized());
    }

    @Test
    void 비슷한_인재는_지금_결과_인물을_같이_넘긴다() throws Exception {
        agent.respond(200, """
                {"people": [{"person_id": "V0002", "name": "이서연", "in_result": true, "busy": "2027-03까지 투입 예정",
                             "overlap": [{"kind": "tech", "names": ["Java"]}]}]}
                """);
        similarPeople("V0067", "{\"resultPeople\": [\"V0002\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.people[0].personId").value("V0002"))
                .andExpect(jsonPath("$.result.people[0].inResult").value(true))
                .andExpect(jsonPath("$.result.people[0].overlap[0].names[0]").value("Java"));
        assertThat(agent.lastPath()).isEqualTo("/graph/people/V0067/similar");
        assertThat(agent.lastBody())
                .contains("\"result_people\":[\"V0002\"]")
                .contains("\"user_id\":\"" + user.getUserId() + "\"");

        similarPeople("V0067", "{}").andExpect(status().isOk());
        assertThat(agent.lastBody()).contains("\"result_people\":[]");

        similarPeople("V0067", "{\"resultPeople\": [\"V 1\"]}").andExpect(status().isBadRequest());
        agent.respond(404, "{\"error\": \"NOT_FOUND\"}");
        similarPeople("V9999", "{}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEARCH4042"));
    }

    @Test
    void 고른_사람들을_비교한다() throws Exception {
        agent.respond(200, """
                {"people": [{"person_id": "V0067", "name": "김민수", "busy": null, "projects": 12},
                            {"person_id": "V0002", "name": "이서연", "busy": "투입 중", "projects": 3}],
                 "together": [{"people": ["V0067", "V0002"], "months": 6, "total": 1, "projects": ["차세대 구축"]}],
                 "kinds": [{"kind": "tech", "total": 1, "rows": [{"name": "Java", "cells": [
                    {"months": 24, "ongoing": false, "last": "2026-03", "level": "상"}, null]}]}]}
                """);
        comparePeople("{\"people\": [\"V0067\", \"V0002\"]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.people[1].personId").value("V0002"))
                .andExpect(jsonPath("$.result.together[0].months").value(6))
                .andExpect(jsonPath("$.result.kinds[0].rows[0].cells", hasSize(2)))
                .andExpect(jsonPath("$.result.kinds[0].rows[0].cells[0].last").value("2026-03"))
                // 안 해 본 것은 칸이 빠지지 않고 null로
                .andExpect(jsonPath("$.result.kinds[0].rows[0].cells[1]").isEmpty());
        assertThat(agent.lastPath()).isEqualTo("/graph/people/compare");
        assertThat(agent.lastBody())
                .contains("\"people\":[\"V0067\",\"V0002\"]")
                .contains("\"user_id\":\"" + user.getUserId() + "\"");

        agent.respond(404, "{\"error\": \"NOT_FOUND\"}");
        comparePeople("{\"people\": [\"V0067\", \"V9999\"]}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEARCH4042"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"people\": [\"V0001\"]}", "{\"people\": [\"V0001\", \"V0001\"]}",
            "{\"people\": [\"V0001\", \"V 2\"]}", "{\"people\": [\"V0001\", null]}",
            "{\"people\": [\"V0001\", \"V0002\", \"V0003\", \"V0004\", \"V0005\", \"V0006\"]}"})
    void 비교는_서로_다른_두_명에서_다섯_명까지만_받는다(String body) throws Exception {
        comparePeople(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"));
        assertThat(agent.lastPath()).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "400, INVALID_CONDITION, 400, COMMON400",
            "404, SESSION_NOT_FOUND, 404, SEARCH4041",
            "502, UPSTREAM_FAILED, 502, SEARCH5021"
    })
    void 조건_빼기_오류도_화면_코드로_바꾼다(int agentStatus, String errorKey, int expectedStatus, String expectedCode)
            throws Exception {
        agent.respond(agentStatus, "{\"error\": \"" + errorKey + "\"}");

        refine("s-1", "0.tech")
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.code").value(expectedCode));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"status\": \"ready\", \"session_id\": \"s-2\", \"shape\": {\"type\": \"find\"}, \"total\": 1, \"rows\": []}",
            "{\"status\": \"end\", \"guide\": \"안내\"}"
    })
    void 조건_빼기_응답에_질문_이름이_없으면_기록을_남기지_않고_502(String body) throws Exception {
        agent.respond(200, body);

        refine("s-1", "0.tech")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("SEARCH5021"));
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10)).isEmpty();
    }

    @Test
    void 조건_빼기에_세션이나_조건이_비면_400() throws Exception {
        refine("", "0.tech").andExpect(status().isBadRequest());
        refine("s-1", " ").andExpect(status().isBadRequest());
    }

    @Test
    void 같은_결과에서_두_번_이어_물으면_둘_다_기록에_갈래로_남는다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, ready(first, 5));
        String historyId = historyIdOf(askQuestion("{\"question\": \"처음 질문\", \"previousSessionId\": null}"));

        // 탭 A: 처음 결과에서 이어 물음 → 붙음
        agent.respond(200, ready(UUID.randomUUID().toString(), 2));
        askQuestion("{\"question\": \"이 중 AWS\", \"previousSessionId\": \"" + first + "\"}")
                .andExpect(jsonPath("$.result.historyId").value(historyId));
        // 탭 B: 같은 처음 결과에서 다른 걸 이어 물음 → 1단계에서 갈라져 저장. 탭 A의 질문도 목록에 있음
        String tabB = UUID.randomUUID().toString();
        agent.respond(200, ready(tabB, 1));
        askQuestion("{\"question\": \"이 중 PM\", \"previousSessionId\": \"" + first + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("ready"))
                .andExpect(jsonPath("$.result.historyId").value(historyId))
                .andExpect(jsonPath("$.result.selectedStep").value(3))
                .andExpect(jsonPath("$.result.canFollowUp").value(true))
                .andExpect(jsonPath("$.result.steps[*].question").value(contains("처음 질문", "이 중 AWS", "이 중 PM")))
                .andExpect(jsonPath("$.result.steps[*].parentStep").value(contains(null, 1, 1)));
        // 탭 B에서 더 이어 물으면 그 갈래에 붙음
        agent.respond(200, ready(UUID.randomUUID().toString(), 4));
        askQuestion("{\"question\": \"그중 시니어\", \"previousSessionId\": \"" + tabB + "\"}")
                .andExpect(jsonPath("$.result.historyId").value(historyId))
                .andExpect(jsonPath("$.result.steps[3].parentStep").value(3));

        List<QuestionHistoryRow> rows = questionHistoryRepository.findVisible(user.getUserId(), 10);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).lastStep()).isEqualTo(4);
        assertThat(rows.get(0).resultCount()).isEqualTo(4);
        // 갈라진 단계만 따로 적음
        assertThat(jdbcTemplate.queryForObject("SELECT step_parents::text FROM search.query_history WHERE history_id = ?",
                String.class, UUID.fromString(historyId))).isEqualTo("{\"3\": 1}");
    }

    @Test
    void 모르는_세션이나_남의_세션으로_이어_물으면_내_새_기록이_생긴다() throws Exception {
        AppUser other = appUserRepository.saveAndFlush(AppUser.create("search-other-user", "unused-hash", "다른 사람", UserRole.USER));
        UUID othersHistory = questionHistoryRepository.create(other.getUserId(), "남의 질문", null);
        String othersSession = UUID.randomUUID().toString();
        sessionHistory.save(othersSession, other.getUserId(), new HistoryLink(othersHistory, 1));

        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        String mine = historyIdOf(askQuestion(
                "{\"question\": \"이 중 PM\", \"previousSessionId\": \"" + othersSession + "\"}"));

        assertThat(mine).isNotEqualTo(othersHistory.toString());
        assertThat(questionHistoryRepository.findVisible(othersHistory, other.getUserId()).get().lastStep()).isEqualTo(1);
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10)).hasSize(1);
    }

    @Test
    void end면_질문_기록을_안_남긴다() throws Exception {
        agent.respond(200, """
                {"status": "end", "guide": "인재 검색과 관계없는 질문이에요."}
                """);

        askQuestion("""
                {"question": "오늘 날씨", "previousSessionId": null}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.historyId").doesNotExist());
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10)).isEmpty();
    }

    @Test
    void 질문에_NUL_문자가_있으면_에이전트를_안_부르고_400() throws Exception {
        askQuestion("{\"question\": \"a\\u0000b\", \"previousSessionId\": null}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"));
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10)).isEmpty();
    }

    @Test
    void count_첫_행이_null이면_결과_인원만_null() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "count"}, "total": 1, "rows": [null]}
                """.formatted(UUID.randomUUID()));
        askQuestion("{\"question\": \"몇 명\", \"previousSessionId\": null}").andExpect(status().isOk());
        assertThat(questionHistoryRepository.findVisible(user.getUserId(), 10).get(0).resultCount()).isNull();
    }

    @Test
    void 결과_인원은_답_모양마다_다르게_읽는다() throws Exception {
        // count: total은 늘 1, 인원은 rows[0].count (에이전트 RETURN count(p) AS count)
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "count"}, "total": 1,
                 "rows": [{"count": 7}]}
                """.formatted(UUID.randomUUID()));
        String countId = historyIdOf(askQuestion("{\"question\": \"SKT 프로젝트 몇 명이 했어?\", \"previousSessionId\": null}"));
        assertThat(questionHistoryRepository.findVisible(UUID.fromString(countId), user.getUserId()).get().resultCount())
                .isEqualTo(7);

        // 0명도 0으로 남김 (null이면 '결과 인원 모름'과 구분이 안 됨)
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "count"}, "total": 1,
                 "rows": [{"count": 0}]}
                """.formatted(UUID.randomUUID()));
        String zeroId = historyIdOf(askQuestion("{\"question\": \"몇 명\", \"previousSessionId\": null}"));
        assertThat(questionHistoryRepository.findVisible(UUID.fromString(zeroId), user.getUserId()).get().resultCount())
                .isZero();

        // Text2Cypher가 답한 인원 질문: shape value, 칸 이름은 count
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "value"}, "columns": ["count"],
                 "rows": [{"count": 12}]}
                """.formatted(UUID.randomUUID()));
        String valueId = historyIdOf(askQuestion("{\"question\": \"KEPLA 2차와 SOFA를 둘 다 한 사람 몇 명\", \"previousSessionId\": null}"));
        assertThat(questionHistoryRepository.findVisible(UUID.fromString(valueId), user.getUserId()).get().resultCount())
                .isEqualTo(12);

        // aggregate: rows[0].people
        String aggSession = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "aggregate", "func": "avg", "field": "days"},
                 "total": 1, "rows": [{"value": 120.5, "people": 4}]}
                """.formatted(aggSession));
        String id = historyIdOf(askQuestion("{\"question\": \"평균\", \"previousSessionId\": null}"));
        assertThat(questionHistoryRepository.findVisible(UUID.fromString(id), user.getUserId()).get().resultCount())
                .isEqualTo(4);

        // group_count: 전체 인원을 몰라서 null. 이어 물으면 앞 단계 인원(4)이 남지 않게 null로 바꿈
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "group_count", "by": "role"},
                 "total": 3, "rows": [{"key": "R1", "label": "PM", "value": 2}]}
                """.formatted(UUID.randomUUID()));
        askQuestion("{\"question\": \"역할별\", \"previousSessionId\": \"" + aggSession + "\"}")
                .andExpect(status().isOk());
        assertThat(questionHistoryRepository.findVisible(UUID.fromString(id), user.getUserId()).get().resultCount())
                .isNull();
    }

    // ---- 결과 다시 열기 (#81) ----

    @Test
    void ready에_쿼리가_오면_저장했다가_결과를_다시_열_때_넘긴다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 1, "rows": [],
                 "cypher": "MATCH (p:Person) WHERE p.id IN $ids RETURN p", "cypher_params": {"ids": ["V0067"]}}
                """.formatted(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"SOFA 사업 PM\", \"previousSessionId\": null}")
                .andExpect(jsonPath("$.result.questions").doesNotExist()));

        String reopened = UUID.randomUUID().toString();
        agent.respond(200, ready(reopened, 1));
        mockMvc.perform(get("/api/v1/search/histories/" + historyId + "/result").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("ready"))
                .andExpect(jsonPath("$.result.sessionId").value(reopened))
                .andExpect(jsonPath("$.result.historyId").value(historyId))
                .andExpect(jsonPath("$.result.questions").value(contains("SOFA 사업 PM")))
                .andExpect(jsonPath("$.result.cypher").doesNotExist());

        assertThat(agent.lastPath()).isEqualTo("/search/replay");
        assertThat(agent.lastBody())
                .contains("\"questions\":[\"SOFA 사업 PM\"]")
                .contains("\"cypher\":\"MATCH (p:Person) WHERE p.id IN $ids RETURN p\"")
                .contains("\"cypher_params\":{\"ids\":[\"V0067\"]}")
                .contains("\"user_id\":\"" + user.getUserId() + "\"")
                .doesNotContain("\"period\"");
        // 다시 연 결과에서 이어 물으면 같은 기록에 붙음
        assertThat(sessionHistory.find(reopened, user.getUserId())).contains(new HistoryLink(UUID.fromString(historyId), 1));
    }

    @Test
    void 이어_물은_기록을_다시_열면_질문을_처음부터_순서대로_준다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, readyWithQuery(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"KEPLA 같이 한 사람\", \"previousSessionId\": null}"));
        String second = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status":"ready","session_id":"%s","shape":{"type":"find"},"total":7,"rows":[],
                 "cypher":"MATCH (m) RETURN m","cypher_params":{"kind":"second"}}
                """.formatted(second));
        askQuestion("{\"question\": \"이 중 Java 쓴 사람\", \"previousSessionId\": \"" + first + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.questions").doesNotExist());
        agent.respond(200, readyWithQuery(UUID.randomUUID().toString()));
        askQuestion("{\"question\": \"그중 DBA\", \"previousSessionId\": \"" + second + "\"}").andExpect(status().isOk());

        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        mockMvc.perform(get("/api/v1/search/histories/" + historyId + "/result").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.questions").value(contains("KEPLA 같이 한 사람", "이 중 Java 쓴 사람", "그중 DBA")))
                .andExpect(jsonPath("$.result.selectedStep").value(3))
                .andExpect(jsonPath("$.result.canFollowUp").value(true))
                .andExpect(jsonPath("$.result.steps[1].resultCount").value(7))
                .andExpect(jsonPath("$.result.steps[1].askedAt").isNotEmpty());

        String reopened = UUID.randomUUID().toString();
        agent.respond(200, ready(reopened, 7));
        String path = "/api/v1/search/histories/" + historyId + "/result";
        mockMvc.perform(get(path).param("step", "2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.selectedStep").value(2))
                .andExpect(jsonPath("$.result.canFollowUp").value(true))
                .andExpect(jsonPath("$.result.questions").value(contains("KEPLA 같이 한 사람", "이 중 Java 쓴 사람")))
                .andExpect(jsonPath("$.result.steps[2].question").value("그중 DBA"));
        assertThat(agent.lastBody()).contains("\"cypher\":\"MATCH (m) RETURN m\"", "\"kind\":\"second\"")
                .doesNotContain("그중 DBA");
        assertThat(sessionHistory.find(reopened, user.getUserId())).contains(new HistoryLink(UUID.fromString(historyId), 2));

        agent.respond(200, readyWithQuery(UUID.randomUUID().toString()));
        askQuestion("{\"question\":\"과거 분기\",\"previousSessionId\":\"" + reopened + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.historyId").value(historyId))
                .andExpect(jsonPath("$.result.selectedStep").value(4))
                .andExpect(jsonPath("$.result.steps[3].parentStep").value(2));

        // 갈라진 단계를 열면 그 갈래의 질문만 (그중 DBA는 빠짐)
        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.questions").value(contains("KEPLA 같이 한 사람", "이 중 Java 쓴 사람", "과거 분기")))
                .andExpect(jsonPath("$.result.steps", hasSize(4)))
                .andExpect(jsonPath("$.result.steps[2].replayable").value(true));
        assertThat(agent.lastBody()).doesNotContain("그중 DBA");

        agent.reset();
        mockMvc.perform(get(path).param("step", "5").header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest());
        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 긴_기록은_화면에_모두_주고_검색_에이전트에는_선택한_단계까지_최근_백_질문을_전달한다() throws Exception {
        UUID userId = user.getUserId();
        ResultQuery query = new ResultQuery("MATCH (p) RETURN p", Map.of());
        UUID historyId = questionHistoryRepository.create(userId, "질문 1", 1, query);
        for (int step = 2; step <= 102; step++) {
            assertThat(questionHistoryRepository.appendFollowup(historyId, userId, step - 1, "질문 " + step, step, query))
                    .contains(step);
        }

        String path = "/api/v1/search/histories/" + historyId + "/result";
        for (int selected : List.of(101, 102)) {
            String replaySession = UUID.randomUUID().toString();
            agent.respond(200, ready(replaySession, selected));
            var request = get(path).header("Authorization", "Bearer " + token);
            if (selected == 101) request.param("step", "101");

            mockMvc.perform(request)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.questions", hasSize(selected)))
                    .andExpect(jsonPath("$.result.questions[0]").value("질문 1"))
                    .andExpect(jsonPath("$.result.steps", hasSize(102)))
                    .andExpect(jsonPath("$.result.selectedStep").value(selected))
                    .andExpect(jsonPath("$.result.canFollowUp").value(true));

            List<String> replayQuestions = JsonPath.read(agent.lastBody(), "$.questions");
            assertThat(replayQuestions).hasSize(100)
                    .first().isEqualTo("질문 " + (selected - 99));
            assertThat(replayQuestions.getLast()).isEqualTo("질문 " + selected);
            assertThat(sessionHistory.find(replaySession, userId)).contains(new HistoryLink(historyId, selected));
        }
    }

    // ---- 기간별 결과, 기간 다시 조회 (#170) ----

    @Test
    void 기간별_결과를_rows와_같은_규칙으로_내려준다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-p", "notes": [], "shape": {"type": "find"}, "total": 2,
                 "rows": [{"person_id": "V0001", "person_name": "가"}, {"person_id": "V0002", "person_name": "나"}],
                 "periods": {"all": {"from": null, "to": null, "total": 2,
                                     "rows": [{"person_id": "V0001", "person_name": "가"}, {"person_id": "V0002", "person_name": "나"}]},
                             "y1": null,
                             "y3": {"from": "2023-01-01", "to": "2026-12-31", "total": 0, "rows": []},
                             "y5": {"from": "2021-01-01", "to": "2026-12-31", "total": 1,
                                    "rows": [{"person_id": "V0002", "person_name": "나"}], "person_ids": ["V0002"]}},
                 "period_unavailable": null}
                """);

        askQuestion("{\"question\": \"신한은행 프론트\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.periods.all.total").value(2))
                .andExpect(jsonPath("$.result.periods.y1").value(nullValue()))
                .andExpect(jsonPath("$.result.periods.y5.from").value("2021-01-01"))
                .andExpect(jsonPath("$.result.periods.y5.total").value(1))
                .andExpect(jsonPath("$.result.periods.y5.rows[0].personId").value("V0002"))
                .andExpect(jsonPath("$.result.periods.y5.personIds[0]").value("V0002"))
                .andExpect(jsonPath("$.result.periods.y5.person_ids").doesNotExist())
                .andExpect(jsonPath("$.result.periodUnavailable").doesNotExist());
    }

    @Test
    void 기간_필터를_못_쓰는_이유를_값_그대로_내려준다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-n", "notes": [], "shape": {"type": "find"}, "total": 0, "rows": [],
                 "periods": null, "period_unavailable": "no_history"}
                """);

        askQuestion("{\"question\": \"AIX 쓸 줄 아는 사람\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.periods").doesNotExist())
                .andExpect(jsonPath("$.result.periodUnavailable").value("no_history"));
    }

    @Test
    void 기간을_골라_다시_열면_replay에_기간을_실어_보낸다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, readyWithQuery(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"신한은행 프론트\", \"previousSessionId\": null}"));

        String reopened = UUID.randomUUID().toString();
        agent.respond(200, ready(reopened, 2));
        mockMvc.perform(get("/api/v1/search/histories/" + historyId + "/result")
                        .param("from", "2019-01-01").param("to", "2020-12-31")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.sessionId").value(reopened))
                .andExpect(jsonPath("$.result.total").value(2))
                .andExpect(jsonPath("$.result.selectedStep").value(1));

        assertThat(agent.lastPath()).isEqualTo("/search/replay");
        assertThat(agent.lastBody()).contains("\"period\":{\"from\":\"2019-01-01\",\"to\":\"2020-12-31\"}");
        // 질문 기록에 단계는 안 쌓이고, 이어 묻기는 같은 기록에 붙음
        assertThat(questionHistoryRepository.findVisible(UUID.fromString(historyId), user.getUserId()).get().lastStep()).isEqualTo(1);
        assertThat(sessionHistory.find(reopened, user.getUserId())).contains(new HistoryLink(UUID.fromString(historyId), 1));
    }

    @ParameterizedTest
    @CsvSource({
            "from, 2019-01-01, , ",
            "to, 2020-12-31, , ",
            "from, 2021-01-01, to, 2020-12-31",
            "from, 2019-13-01, to, 2020-12-31"
    })
    void 기간_다시_열기_값이_잘못되면_400(String key1, String value1, String key2, String value2) throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, readyWithQuery(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"신한은행 프론트\", \"previousSessionId\": null}"));
        String path = "/api/v1/search/histories/" + historyId + "/result";
        var request = get(path).param(key1, value1).header("Authorization", "Bearer " + token);
        if (key2 != null) {
            request = request.param(key2, value2);
        }
        String before = agent.lastPath();

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON400"));
        assertThat(agent.lastPath()).isEqualTo(before);
    }

    private static String readyWithQuery(String sessionId) {
        return """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 1, "rows": [],
                 "cypher": "MATCH (p) RETURN p", "cypher_params": {}}
                """.formatted(sessionId);
    }

    @Test
    void 긴_조건_블록은_재생성하고_원문이_필요한_긴_쿼리는_열_수_있는_다른_단계를_준다() throws Exception {
        UUID userId = user.getUserId();
        String boundaryCypher = "RETURN '" + "🙂".repeat(9_991) + "'";
        String oversizedCypher = boundaryCypher + " ";
        UUID historyId = questionHistoryRepository.create(userId, "경계 길이", 1,
                new ResultQuery(boundaryCypher, Map.of()));
        Map<String, Object> structured = JsonPath.parse("""
                {"result":{"fallback":null,"blocks":[],"answer_shape":{"type":"find"}},
                 "session":{"question":"조건 블록","decomposed":{}}}
                """).json();
        Map<String, Object> fallback = Map.of(
                "result", Map.of("fallback", Map.of("reason", "complex"), "blocks", List.of()),
                "session", Map.of("question", "원문 실행", "decomposed", Map.of()));
        assertThat(questionHistoryRepository.appendFollowup(historyId, userId, 1, "조건 블록", 2,
                new ResultQuery(oversizedCypher, structured))).contains(2);
        assertThat(questionHistoryRepository.appendFollowup(historyId, userId, 2, "원문 실행", 3,
                new ResultQuery(oversizedCypher, fallback))).contains(3);
        String path = "/api/v1/search/histories/" + historyId + "/result";

        agent.reset();
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEARCH4091"))
                .andExpect(jsonPath("$.result.steps[*].replayable").value(contains(true, true, false)));
        assertThat(agent.lastPath()).isNull();

        agent.respond(200, ready(UUID.randomUUID().toString(), 2));
        mockMvc.perform(get(path).param("step", "2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.selectedStep").value(2));
        assertThat(JsonPath.<String>read(agent.lastBody(), "$.cypher")).isEmpty();
        assertThat(JsonPath.<String>read(agent.lastBody(), "$.cypher_params.session.question")).isEqualTo("조건 블록");

        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        mockMvc.perform(get(path).param("step", "1").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        assertThat(JsonPath.<String>read(agent.lastBody(), "$.cypher")).isEqualTo(boundaryCypher);
    }

    @Test
    void 마지막_단계가_재현_불가면_409에_열_수_있는_앞_단계를_준다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 1, "rows": [],
                 "cypher": "MATCH (p) RETURN p", "cypher_params": {}}
                """.formatted(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"처음\", \"previousSessionId\": null}"));
        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        askQuestion("{\"question\": \"이 중 PM\", \"previousSessionId\": \"" + first + "\"}").andExpect(status().isOk());

        agent.reset();
        mockMvc.perform(get("/api/v1/search/histories/" + historyId + "/result").header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEARCH4091"))
                .andExpect(jsonPath("$.result.selectedStep").value(2))
                .andExpect(jsonPath("$.result.steps[0].replayable").value(true))
                .andExpect(jsonPath("$.result.steps[1].replayable").value(false));
        assertThat(agent.lastPath()).isNull();
    }

    @Test
    void 단계_보관_전_기록은_마지막_결과만_다시_열린다() throws Exception {
        UUID historyId = jdbcTemplate.queryForObject("""
                INSERT INTO search.query_history (user_id, question_text, followups, last_step, cypher)
                VALUES (?, '이전 첫 질문', '["이전 마지막 질문"]', 2, 'MATCH (p) RETURN p')
                RETURNING history_id
                """, UUID.class, user.getUserId());
        String path = "/api/v1/search/histories/" + historyId + "/result";
        mockMvc.perform(get(path).param("step", "1").header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEARCH4091"));
        assertThat(agent.lastPath()).isNull();
        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        mockMvc.perform(get(path).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.steps[0].replayable").value(false))
                .andExpect(jsonPath("$.result.steps[1].replayable").value(true))
                .andExpect(jsonPath("$.result.selectedStep").value(2));

        // 롤링 배포 중 이전 바이너리와 같은 UPDATE는 보관 열을 직접 쓰지 않는다.
        jdbcTemplate.update("""
                UPDATE search.query_history
                   SET followups = followups || '["배포 중 이어 묻기"]'::jsonb,
                       last_step = last_step + 1, cypher = '', cypher_params = '{}', updated_at = now()
                 WHERE history_id = ?
                """, historyId);
        agent.respond(200, ready(UUID.randomUUID().toString(), 1));
        mockMvc.perform(get(path).param("step", "2").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.selectedStep").value(2))
                .andExpect(jsonPath("$.result.canFollowUp").value(true))
                .andExpect(jsonPath("$.result.steps[*].parentStep").value(contains(null, 1, 2)))
                .andExpect(jsonPath("$.result.steps[1].replayable").value(true));
        assertThat(agent.lastBody()).contains("\"cypher\":\"MATCH (p) RETURN p\"");
    }

    @Test
    void 에이전트가_다시_만들_수_없다고_하면_다시_열기는_409이고_이어_묻기_연결을_남기지_않는다() throws Exception {
        String first = UUID.randomUUID().toString();
        agent.respond(200, """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": 1, "rows": [],
                 "cypher": "MATCH (p:Person) WHERE p.id IN $ids RETURN p", "cypher_params": {"ids": ["V0067"]}}
                """.formatted(first));
        String historyId = historyIdOf(askQuestion("{\"question\": \"SOFA 사업 PM\", \"previousSessionId\": null}"));

        agent.respond(409, "{\"error\": \"NOT_REPLAYABLE\"}");
        mockMvc.perform(get("/api/v1/search/histories/" + historyId + "/result").header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEARCH4091"))
                .andExpect(jsonPath("$.result.selectedStep").value(1))
                .andExpect(jsonPath("$.result.steps[0].replayable").value(false));
        assertThat(agent.lastPath()).isEqualTo("/search/replay");
        // 처음 검색의 연결은 그대로 (409면 reopen이 sessionHistory.save까지 가지 않음)
        assertThat(sessionHistory.find(first, user.getUserId())).contains(new HistoryLink(UUID.fromString(historyId), 1));
    }

    @Test
    void 남의_기록은_다시_열면_404() throws Exception {
        AppUser other = appUserRepository.saveAndFlush(AppUser.create("search-reopen-other", "unused-hash", "다른 사람", UserRole.USER));
        UUID othersHistory = questionHistoryRepository.create(other.getUserId(), "남의 질문", 1,
                new QuestionHistoryRepository.ResultQuery("MATCH (p) RETURN p", java.util.Map.of()));

        mockMvc.perform(get("/api/v1/search/histories/" + othersHistory + "/result").header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEARCH4043"));
        assertThat(agent.lastPath()).isNull();
    }

    private static String ready(String sessionId, int total) {
        return """
                {"status": "ready", "session_id": "%s", "notes": [], "shape": {"type": "find"}, "total": %d, "rows": []}
                """.formatted(sessionId, total);
    }

    private static String historyIdOf(ResultActions result) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(
                result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.result.historyId");
    }

    private ResultActions askQuestion(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/search/questions")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions refine(String sessionId, String remove) throws Exception {
        return refineWith("{\"sessionId\": \"%s\", \"remove\": \"%s\"}".formatted(sessionId, remove));
    }

    private ResultActions refineWith(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/search/refine")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions comparePeople(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/people/compare")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions similarPeople(String personId, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/people/" + personId + "/similar")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    /** 다음 요청에 줄 응답을 정해 두고, 받은 요청 경로와 본문을 기록함 */
    private static final class FakeAgent {

        private final HttpServer server;
        private volatile int status;
        private volatile String responseBody;
        private volatile long delayMillis;
        private volatile String lastPath;
        private volatile String lastQuery;
        private volatile String lastMethod;
        private volatile String lastBody;
        private volatile String lastInternalToken;

        private FakeAgent(HttpServer server) {
            this.server = server;
        }

        static FakeAgent start() {
            try {
                HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                FakeAgent agent = new FakeAgent(server);
                server.createContext("/", exchange -> {
                    agent.lastPath = exchange.getRequestURI().getPath();
                    // 인코딩된 그대로 (이중 인코딩을 잡으려고)
                    agent.lastQuery = exchange.getRequestURI().getRawQuery();
                    agent.lastMethod = exchange.getRequestMethod();
                    agent.lastInternalToken = exchange.getRequestHeaders().getFirst("X-Internal-Token");
                    agent.lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    sleep(agent.delayMillis);
                    byte[] bytes = agent.responseBody.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    try {
                        exchange.sendResponseHeaders(agent.status, bytes.length);
                        try (OutputStream out = exchange.getResponseBody()) {
                            out.write(bytes);
                        }
                    } catch (IOException ignored) {
                        // 타임아웃 테스트에서 클라이언트가 먼저 끊은 경우
                    }
                });
                server.start();
                return agent;
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void reset() {
            respond(200, "{}");
            lastPath = null;
            lastQuery = null;
            lastMethod = null;
            lastBody = null;
            lastInternalToken = null;
        }

        void respond(int status, String body) {
            respondAfter(0, status, body);
        }

        void respondAfter(long delayMillis, int status, String body) {
            this.delayMillis = delayMillis;
            this.status = status;
            this.responseBody = body;
        }

        String lastPath() {
            return lastPath;
        }

        String lastBody() {
            return lastBody;
        }

        String lastQuery() {
            return lastQuery;
        }

        String lastMethod() {
            return lastMethod;
        }

        String lastInternalToken() {
            return lastInternalToken;
        }

        void stop() {
            server.stop(0);
        }

        private static void sleep(long millis) {
            try {
                Thread.sleep(millis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
