package com.jevexplore.server.domain.search.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;

/**
 * 검색 에이전트(FastAPI) 내부 호출. 질문 이해부터 Neo4j 조회까지 에이전트가 하고 여기선 전달만 함.
 * 요청·응답 본문에 실명이 들어가니 로그에 남기지 않음
 */
@Slf4j
@Component
@EnableConfigurationProperties(SearchAgentProperties.class)
public class SearchAgentClient {

    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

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
        RestClient.Builder builder = RestClient.builder().requestFactory(requestFactory);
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

    public AgentSearchResponse sendAnswers(String sessionId, Map<String, List<Integer>> answers, String userId) {
        return post("/search/answers", new AnswerRequest(sessionId, answers, userId));
    }

    private AgentSearchResponse post(String path, Object body) {
        if (!configured) {
            log.error("SEARCH_AGENT_BASE_URL이 설정되지 않아 검색 에이전트를 부를 수 없음");
            throw new ApiException(ErrorStatus.INTERNAL_SERVER_ERROR);
        }
        try {
            return restClient.post()
                    .uri(path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(AgentSearchResponse.class);
        } catch (RestClientResponseException e) {
            throw new ApiException(toErrorStatus(e));
        } catch (ResourceAccessException e) {
            // 연결 실패, 타임아웃. 메시지엔 주소와 원인만 있고 본문은 없음
            log.warn("검색 에이전트 호출 실패: {}", e.getMessage());
            throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        }
    }

    /** 에이전트는 HTTP 상태 + {"error": "<키>"}로 응답함. CONFIG_MISSING, 모르는 키는 서버 오류로 */
    private ErrorStatus toErrorStatus(RestClientResponseException e) {
        String errorKey = errorKey(e);
        return switch (errorKey) {
            case "INVALID_PREVIOUS" -> ErrorStatus.SEARCH_INVALID_PREVIOUS;
            case "INVALID_ANSWER" -> ErrorStatus.SEARCH_INVALID_ANSWER;
            case "SESSION_NOT_FOUND" -> ErrorStatus.SEARCH_SESSION_NOT_FOUND;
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

    private record QuestionRequest(
            String question,
            @JsonProperty("previous_session_id") String previousSessionId,
            @JsonProperty("user_id") String userId) {
    }

    private record AnswerRequest(
            @JsonProperty("session_id") String sessionId,
            Map<String, List<Integer>> answers,
            @JsonProperty("user_id") String userId) {
    }

    private record ErrorBody(String error) {
    }
}
