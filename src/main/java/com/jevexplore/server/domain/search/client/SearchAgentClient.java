package com.jevexplore.server.domain.search.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.SearchRefineRequest;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 검색 에이전트(FastAPI) 내부 호출. 질문 이해부터 Neo4j 조회까지 에이전트가 하고 여기선 전달만 함.
 * 요청·응답 본문에 실명이 들어가니 로그에 남기지 않음
 */
@Slf4j
@Component
@EnableConfigurationProperties(SearchAgentProperties.class)
public class SearchAgentClient {

    // jeve-graphdb agent/server.py의 Replay 요청 제한
    private static final int REPLAY_QUESTION_LIMIT = 100;
    private static final int REPLAY_CYPHER_LIMIT = 10_000;

    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };

    private final RestClient restClient;
    private final boolean configured;

    public SearchAgentClient(SearchAgentProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)   // uvicorn은 HTTP/2 업그레이드 요청을 안 받음
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        // 에이전트는 55초 넘으면 UPSTREAM_FAILED로 끊어 줌. 그보다 길게 잡아야 에이전트 오류를 먼저 받음
        requestFactory.setReadTimeout(properties.readTimeout());

        this.configured = StringUtils.hasText(properties.baseUrl());
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(requestFactory)
                // 리다이렉트는 안 따라감. 3xx 본문을 정상 결과로 읽지 않게 외부 호출 실패로
                .defaultStatusHandler(status -> status.is3xxRedirection(), (request, response) -> {
                    throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
                });
        if (configured) {
            builder.baseUrl(properties.baseUrl());
        }
        // 클러스터에 Pod 간 NetworkPolicy가 없어서, 다른 Pod가 user_id를 바꿔 직접 부르지 못하게 에이전트가 이 값을 확인함
        if (StringUtils.hasText(properties.internalToken())) {
            builder.defaultHeader(INTERNAL_TOKEN_HEADER, properties.internalToken());
        }
        this.restClient = builder.build();
    }

    public AgentSearchResponse sendQuestion(String question, String previousSessionId, String userId) {
        return post("/search/questions", new QuestionRequest(question, previousSessionId, userId));
    }

    /** 앞 검색에서 조건 하나를 빼거나 더하거나, 정렬만 바꿔 다시 검색 (명세 9절). 응답은 ready와 같은 모양에 question이 더 있다 */
    public AgentSearchResponse refine(SearchRefineRequest request, String userId) {
        return post("/search/refine", new RefineRequest(request.sessionId(), request.remove(), request.add(), request.order(), userId));
    }

    /** 예시 질문 (명세 10절) */
    public Map<String, Object> examples() {
        return call(() -> restClient.get().uri("/search/examples").retrieve().body(MAP));
    }

    /**
     * 저장된 쿼리로 결과 다시 만들기 (명세 8절). 이어 묻기 맥락은 cypherParams의 세션에 있고, 질문은 참고용이다.
     * 응답은 질문 보내기의 ready와 같은 모양에 새 session_id.
     * period가 있으면 그 기간 결과만 다시 만든다 (#170). 없으면 period 칸을 안 보낸다
     */
    public AgentSearchResponse replay(List<String> questions, String cypher, Map<String, Object> cypherParams,
                                      String userId, ReplayPeriod period) {
        int first = Math.max(0, questions.size() - REPLAY_QUESTION_LIMIT);
        return post("/search/replay", new ReplayRequest(questions.subList(first, questions.size()),
                cypher, cypherParams, userId, period));
    }

    /** 다시 열 때 고른 기간. 에이전트는 YYYY-MM-DD 글자로 받는다 */
    public record ReplayPeriod(String from, String to) {

        public static ReplayPeriod of(LocalDate from, LocalDate to) {
            return new ReplayPeriod(from.toString(), to.toString());
        }
    }

    public static Optional<String> replayCypher(String cypher, Map<String, Object> cypherParams) {
        if (!StringUtils.hasText(cypher)) {
            return Optional.empty();
        }
        if (cypher.codePointCount(0, cypher.length()) <= REPLAY_CYPHER_LIMIT) {
            return Optional.of(cypher);
        }
        // 조건 블록 검색은 에이전트가 저장된 result에서 쿼리를 재생성한다. Text2Cypher는 원문이 필요하다.
        if (cypherParams != null && cypherParams.get("result") instanceof Map<?, ?> result
                && result.get("blocks") instanceof List<?>
                && cypherParams.get("session") instanceof Map<?, ?>) {
            Object fallback = result.get("fallback");
            if (fallback == null || Boolean.FALSE.equals(fallback)) {
                return Optional.of("");
            }
        }
        return Optional.empty();
    }

    /** 노드 이웃 (명세 4절). 그래프에 없는 노드면 SEARCH4042 */
    public Map<String, Object> neighbors(String nodeId, int limit, String userId) {
        return call(() -> restClient.get()
                .uri(uri -> uri.path("/graph/nodes/{nodeId}/neighbors")
                        .queryParam("user_id", "{userId}")
                        .queryParam("limit", "{limit}")
                        .build(Map.of("nodeId", nodeId, "userId", userId, "limit", limit)))
                .retrieve()
                .body(MAP));
    }

    /** 그래프에서 다시 묻기 (명세 5절) */
    public Map<String, Object> queryGraph(String sessionId, String question, List<String> resultPeople,
                                          List<String> excluded, String userId) {
        return call(() -> restClient.post()
                .uri("/graph/query")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new GraphQueryRequest(sessionId, question, resultPeople, excluded, userId))
                .retrieve()
                .body(MAP));
    }

    /** 인물 프로젝트 이력 (명세 6절). sessionId, programCode는 없으면 안 보냄 */
    public Map<String, Object> personProjects(String personId, String sessionId, String programCode,
                                              String userId) {
        return call(() -> restClient.get()
                .uri(uri -> {
                    // 값은 전부 URI 변수로 바인딩. 세션 id는 에이전트가 준 불투명한 값이라 '{'가 들어 있어도 템플릿으로 안 읽게
                    Map<String, Object> variables = new HashMap<>();
                    variables.put("personId", personId);
                    variables.put("userId", userId);
                    uri.path("/graph/people/{personId}/projects").queryParam("user_id", "{userId}");
                    // 빈 문자열만 생략. 공백만 있는 세션 id는 그대로 넘겨서 에이전트가 SESSION_NOT_FOUND로 거절하게
                    if (StringUtils.hasLength(sessionId)) {
                        uri.queryParam("session_id", "{sessionId}");
                        variables.put("sessionId", sessionId);
                    }
                    if (StringUtils.hasLength(programCode)) {
                        uri.queryParam("program_code", "{programCode}");
                        variables.put("programCode", programCode);
                    }
                    return uri.build(variables);
                })
                .retrieve()
                .body(MAP));
    }

    /** 경력이 비슷한 사람 (명세 11절). 그래프에 없는 사람이면 SEARCH4042 */
    public Map<String, Object> similarPeople(String personId, List<String> resultPeople, String userId) {
        return call(() -> restClient.post()
                .uri("/graph/people/{personId}/similar", personId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new SimilarRequest(resultPeople, userId))
                .retrieve()
                .body(MAP));
    }

    /** 고른 사람 비교 (명세 12절). 그래프에 없는 사람이 있으면 SEARCH4042 */
    public Map<String, Object> comparePeople(List<String> people, String userId) {
        return call(() -> restClient.post()
                .uri("/graph/people/compare")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CompareRequest(people, userId))
                .retrieve()
                .body(MAP));
    }

    private AgentSearchResponse post(String path, Object body) {
        return call(() -> restClient.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(AgentSearchResponse.class));
    }

    /** 설정 확인, 오류 키 변환을 한 곳에서. 응답 본문이 비어 있으면 에이전트 문제로 봄 */
    private <T> T call(java.util.function.Supplier<T> request) {
        if (!configured) {
            log.error("SEARCH_AGENT_BASE_URL이 설정되지 않아 검색 에이전트를 부를 수 없음");
            throw new ApiException(ErrorStatus.INTERNAL_SERVER_ERROR);
        }
        try {
            T body = request.get();
            if (body == null) {
                log.warn("검색 에이전트 응답 본문이 비어 있음");
                throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
            }
            return body;
        } catch (RestClientResponseException e) {
            // 앞단 프록시가 본문 없이 502, 504를 준 경우 등. 오류 키가 없으니 외부 호출 실패로
            if (e.getResponseBodyAsByteArray().length == 0) {
                log.warn("검색 에이전트 오류 응답 본문 없음 status={}", e.getStatusCode().value());
                throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
            }
            throw new ApiException(toErrorStatus(e));
        } catch (ResourceAccessException e) {
            // 연결 실패, 타임아웃. 메시지엔 요청 경로, 쿼리(인물 id, user_id)가 들어가서 원인 종류만 남김
            log.warn("검색 에이전트 호출 실패: {}", e.getMostSpecificCause().getClass().getSimpleName());
            throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        } catch (RestClientException e) {
            // 200인데 JSON이 잘렸거나 모양이 다름. 메시지에 본문이 들어갈 수 있어서 안 남김
            log.warn("검색 에이전트 응답을 읽지 못함: {}", e.getClass().getSimpleName());
            throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        }
    }

    /** 에이전트는 HTTP 상태 + {"error": "<키>"}로 응답함. CONFIG_MISSING, 모르는 키는 서버 오류로 */
    private ErrorStatus toErrorStatus(RestClientResponseException e) {
        String errorKey = errorKey(e);
        // 오류 키 없이 앞단 프록시가 502, 503, 504 오류 페이지(HTML)를 준 경우. 본문 없을 때와 같게 외부 호출 실패로
        int status = e.getStatusCode().value();
        if (errorKey.isEmpty() && (status == 502 || status == 503 || status == 504)) {
            return ErrorStatus.SEARCH_UPSTREAM_FAILED;
        }
        return switch (errorKey) {
            case "INVALID_PREVIOUS" -> ErrorStatus.SEARCH_INVALID_PREVIOUS;
            // 조건 빼기, 더하기, 정렬 바꾸기인데 그 세션에서 쓸 수 없는 key (jeve-graphdb#212, #222). 화면이 준 key를 그대로 보내면 안 남
            case "INVALID_CONDITION" -> ErrorStatus.BAD_REQUEST;
            case "SESSION_NOT_FOUND" -> ErrorStatus.SEARCH_SESSION_NOT_FOUND;
            case "NOT_FOUND" -> ErrorStatus.SEARCH_NOT_FOUND;
            // 다시 열기(POST /search/replay)에서 저장된 기록을 지금 그래프로 다시 만들 수 없음 (jeve-graphdb#120).
            // 다시 시도해도 같아서 502가 아니라 409로, 화면은 "새 검색으로 다시 실행" 안내
            case "NOT_REPLAYABLE" -> ErrorStatus.SEARCH_HISTORY_NOT_REPLAYABLE;
            // 기간 다시 조회인데 기간 필터 대상이 아니거나 기간을 넣을 수 없는 옛 Text2Cypher 기록 (jeve-graphdb#186)
            case "PERIOD_UNAVAILABLE" -> ErrorStatus.SEARCH_PERIOD_UNAVAILABLE;
            case "UPSTREAM_FAILED" -> ErrorStatus.SEARCH_UPSTREAM_FAILED;
            default -> {
                log.error("검색 에이전트 오류 status={}, error={}", e.getStatusCode().value(), errorKey);
                yield ErrorStatus.INTERNAL_SERVER_ERROR;
            }
        };
    }

    /** 앞단 프록시가 HTML 오류 페이지를 주는 경우처럼 형식이 다르면 빈 문자열 */
    private String errorKey(RestClientResponseException e) {
        try {
            ErrorBody body = e.getResponseBodyAs(ErrorBody.class);
            return body == null || body.error() == null ? "" : body.error();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private record ReplayRequest(
            List<String> questions,
            String cypher,
            @JsonProperty("cypher_params") Map<String, Object> cypherParams,
            @JsonProperty("user_id") String userId,
            @JsonInclude(JsonInclude.Include.NON_NULL) ReplayPeriod period) {
    }

    private record QuestionRequest(
            String question,
            @JsonProperty("previous_session_id") String previousSessionId,
            @JsonProperty("user_id") String userId) {
    }

    private record RefineRequest(
            @JsonProperty("session_id") String sessionId,
            @JsonInclude(JsonInclude.Include.NON_NULL) String remove,
            @JsonInclude(JsonInclude.Include.NON_NULL) String add,
            @JsonInclude(JsonInclude.Include.NON_NULL) String order,
            @JsonProperty("user_id") String userId) {
    }

    private record SimilarRequest(
            @JsonProperty("result_people") List<String> resultPeople,
            @JsonProperty("user_id") String userId) {
    }

    private record CompareRequest(
            List<String> people,
            @JsonProperty("user_id") String userId) {
    }

    private record GraphQueryRequest(
            @JsonProperty("session_id") String sessionId,
            String question,
            @JsonProperty("result_people") List<String> resultPeople,
            List<String> excluded,
            @JsonProperty("user_id") String userId) {
    }

    private record ErrorBody(String error) {
    }
}
