package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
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

    private AppUser user;
    private String token;

    @BeforeEach
    void setUp() {
        user = appUserRepository.save(AppUser.create("search-test-user", "unused-hash", "검색 테스트", UserRole.USER));
        token = jwtProvider.createAccessToken(user.getUserId(), "USER");
        agent.reset();
    }

    @Test
    void ready_응답을_camelCase로_바꿔서_공통_응답으로_감싼다() throws Exception {
        agent.respond(200, """
                {"status": "ready", "session_id": "s-1", "notes": ["'금융' 후보를 모두 넣었어요"],
                 "shape": {"type": "top_n", "by": "days", "n": 3}, "total": 1,
                 "rows": [{"person_id": "V0067", "name": "김민수", "value": 2140}]}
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
    void end면_guide만_준다() throws Exception {
        agent.respond(200, """
                {"status": "end", "guide": "거주지 정보는 데이터에 없어요."}
                """);

        askQuestion("""
                {"question": "서울 사는 사람"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("end"))
                .andExpect(jsonPath("$.result.guide").value("거주지 정보는 데이터에 없어요."))
                .andExpect(jsonPath("$.result.sessionId").doesNotExist())
                .andExpect(jsonPath("$.result.rows").doesNotExist());
    }

    @Test
    void ask_보기의_codes는_빼고_isNone으로_준다() throws Exception {
        agent.respond(200, """
                {"status": "ask", "session_id": "s-2", "questions": [
                  {"id": "q1", "text": "'김민수'님이 두 명 있어요. 누구인가요?", "multi": false, "options": [
                    {"label": "김민수 · Hi-Tech사업팀", "codes": ["V0067"]},
                    {"label": "둘 다 아니에요", "codes": []}]}]}
                """);

        mockMvc.perform(post("/api/v1/search/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionId": "s-1", "answers": {"q1": [2]}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.questions[0].questionId").value("q1"))
                .andExpect(jsonPath("$.result.questions[0].multi").value(false))
                .andExpect(jsonPath("$.result.questions[0].options[0].isNone").value(false))
                .andExpect(jsonPath("$.result.questions[0].options[1].isNone").value(true))
                .andExpect(jsonPath("$.result.questions[0].options[0].codes").doesNotExist());

        assertThat(agent.lastPath()).isEqualTo("/search/answers");
        assertThat(agent.lastBody())
                .contains("\"session_id\":\"s-1\"")
                .contains("\"answers\":{\"q1\":[2]}")
                .contains("\"user_id\":\"" + user.getUserId() + "\"");
    }

    @ParameterizedTest
    @CsvSource({
            "400, INVALID_PREVIOUS, 400, SEARCH4001",
            "400, INVALID_ANSWER, 400, SEARCH4002",
            "404, SESSION_NOT_FOUND, 404, SEARCH4041",
            "502, UPSTREAM_FAILED, 502, SEARCH5021",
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

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"q1\": null}",
            "{\"q1\": []}",
            "{\"q1\": [null]}",
            "{\"q1\": [-1]}"
    })
    void 답_번호가_비었거나_음수면_에이전트를_부르지_않고_400(String answers) throws Exception {
        mockMvc.perform(post("/api/v1/search/answers")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\": \"s-1\", \"answers\": " + answers + "}"))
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

    private ResultActions askQuestion(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/search/questions")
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
