package com.jevexplore.server.domain.review.client;

import com.jevexplore.server.domain.review.dto.ChangeFilter;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;

import java.net.http.HttpClient;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 정규화 서버(jeve-jev FastAPI) 검토 API 내부 호출. 승인 저장, 참여 재계산, outbox는 정규화 서버가 한 트랜잭션에서 함.
 * Spring은 같은 결정을 DB에 따로 안 씀 (jev DESIGN.md). 요청, 응답 본문에 실명과 이력이 있어서 로그에 안 남김
 */
@Slf4j
@Component
@EnableConfigurationProperties(NormalizationApiProperties.class)
public class NormalizationApiClient {

    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";
    private static final String TOTAL_COUNT_HEADER = "X-Total-Count";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP = new ParameterizedTypeReference<>() {
    };
    private static final ParameterizedTypeReference<List<Map<String, Object>>> LIST =
            new ParameterizedTypeReference<>() {
            };

    private final RestClient restClient;
    private final boolean configured;

    public NormalizationApiClient(NormalizationApiProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)   // uvicorn은 HTTP/2 업그레이드 요청을 안 받음
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());

        this.configured = StringUtils.hasText(properties.baseUrl());
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(requestFactory)
                // 리다이렉트는 안 따라감. 3xx 본문을 정상 결과로 읽지 않게
                .defaultStatusHandler(status -> status.is3xxRedirection(), (request, response) -> {
                    throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
                });
        if (configured) {
            builder.baseUrl(properties.baseUrl());
        }
        if (StringUtils.hasText(properties.internalToken())) {
            builder.defaultHeader(INTERNAL_TOKEN_HEADER, properties.internalToken());
        }
        this.restClient = builder.build();
    }

    /**
     * GET /reviews. personId가 비면 안 보냄. X-Total-Count 헤더가 있으면 전체 건수로 함께 반환(#109).
     * branches(갈래)·confidences(확신도 구간)는 값마다 같은 이름으로 반복해서 보냄(#139)
     */
    public ReviewPage listReviews(String personId, String status, int limit, int offset,
                                  List<String> branches, List<String> confidences) {
        ResponseEntity<List<Map<String, Object>>> entity = call(() -> restClient.get()
                .uri(uri -> {
                    Map<String, Object> variables = new HashMap<>();
                    variables.put("status", status);
                    variables.put("limit", limit);
                    variables.put("offset", offset);
                    uri.path("/reviews")
                            .queryParam("status", "{status}")
                            .queryParam("limit", "{limit}")
                            .queryParam("offset", "{offset}");
                    if (StringUtils.hasLength(personId)) {
                        uri.queryParam("person_id", "{personId}");
                        variables.put("personId", personId);
                    }
                    addRepeated(uri, variables, "branch", branches);
                    addRepeated(uri, variables, "confidence", confidences);
                    return uri.build(variables);
                })
                .retrieve()
                .toEntity(LIST));
        List<Map<String, Object>> reviews = entity.getBody();
        if (reviews == null) {
            log.warn("정규화 서버 응답 본문이 비어 있음");
            throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
        }
        // [null], [{}]처럼 카드가 빠진 목록은 화면이 못 그림. 빈 목록([])은 정상
        reviews.forEach(NormalizationApiClient::requireReview);
        Long totalCount = parseTotalCount(entity.getHeaders().getFirst(TOTAL_COUNT_HEADER));
        return new ReviewPage(reviews, totalCount);
    }

    public record ReviewPage(List<Map<String, Object>> reviews, Long totalCount) {
    }

    private static Long parseTotalCount(String header) {
        if (!StringUtils.hasText(header)) {
            return null;
        }
        try {
            long value = Long.parseLong(header.trim());
            if (value < 0) {
                log.warn("정규화 서버 X-Total-Count 헤더가 음수임: {}", header);
                return null;
            }
            return value;
        } catch (NumberFormatException e) {
            log.warn("정규화 서버 X-Total-Count 헤더 파싱 실패: {}", header);
            return null;
        }
    }

    /** POST /reviews. 이미 열린 카드면 그 카드를 그대로 돌려줌 */
    public Map<String, Object> openReview(Map<String, Object> body) {
        return requireReview(call(() -> restClient.post()
                .uri("/reviews")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(MAP)));
    }

    /** POST /reviews/{task_id}/decision */
    public Map<String, Object> decide(long taskId, Map<String, Object> body) {
        return requireReview(call(() -> restClient.post()
                .uri("/reviews/{taskId}/decision", Map.of("taskId", taskId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(MAP)));
    }

    /** GET /dashboard/summary (jeve-jev #38) */
    public Map<String, Object> dashboardSummary(int top) {
        return call(() -> restClient.get()
                .uri("/dashboard/summary?top={top}", Map.of("top", top))
                .retrieve()
                .body(MAP));
    }

    /**
     * GET /changes (jeve-jev #38). before가 비거나 공백뿐이면 안 보냄.
     * 조건(#139)은 있는 것만 보냄. 목록 값은 같은 이름으로 반복, since는 ISO-8601(시간대 포함)
     */
    public Map<String, Object> listChanges(int limit, String before, ChangeFilter filter) {
        return requireChanges(call(() -> restClient.get()
                .uri(uri -> {
                    Map<String, Object> variables = new HashMap<>();
                    variables.put("limit", limit);
                    uri.path("/changes").queryParam("limit", "{limit}");
                    if (StringUtils.hasText(before)) {
                        uri.queryParam("before", "{before}");
                        variables.put("before", before);
                    }
                    addRepeated(uri, variables, "source", filter.sources());
                    addRepeated(uri, variables, "action", filter.actions());
                    addRepeated(uri, variables, "actor", filter.actors());
                    if (filter.since() != null) {
                        uri.queryParam("since", "{since}");
                        // toString()은 0초를 빼서(T00:00+09:00) 초까지 찍는 ISO 형식으로
                        variables.put("since", filter.since().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
                    }
                    if (filter.q() != null) {
                        uri.queryParam("q", "{q}");
                        variables.put("q", filter.q());
                        addRepeated(uri, variables, "q_actor", filter.qActors());
                    }
                    return uri.build(variables);
                })
                .retrieve()
                .body(MAP)));
    }

    /** 값을 URI 변수로 바인딩해서 같은 이름으로 반복 (값의 {, &를 템플릿·구분자로 읽지 않게) */
    private static void addRepeated(org.springframework.web.util.UriBuilder uri, Map<String, Object> variables,
                                    String name, List<String> values) {
        if (values == null) {
            return;
        }
        for (int i = 0; i < values.size(); i++) {
            String key = name + i;
            uri.queryParam(name, "{" + key + "}");
            variables.put(key, values.get(i));
        }
    }

    private static Map<String, Object> requireChanges(Map<String, Object> response) {
        if (response == null || !(response.get("changes") instanceof List<?> items)) {
            log.warn("정규화 서버 처리 내역 응답에 changes 배열이 없음");
            throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
        }
        for (Object item : items) {
            if (!(item instanceof Map<?, ?>)) {
                log.warn("정규화 서버 처리 내역 응답에 객체가 아닌 항목이 포함됨");
                throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
            }
        }
        return response;
    }

    /**
     * 카드 모양(card)은 갈래마다 달라서 안 보고, 다음 결정에 꼭 필요한 task_id, decision_revision만 확인.
     * 없으면 화면이 결정 요청을 못 만드니 외부 호출 실패로
     */
    private static Map<String, Object> requireReview(Map<String, Object> review) {
        if (review == null
                || !isPositiveLong(review.get("task_id"))
                || !isPositiveLong(review.get("decision_revision"))) {
            log.warn("정규화 서버 검토 카드에 task_id, decision_revision이 없음");
            throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
        }
        return review;
    }

    /** 결정 API가 받는 양의 long인지 (JSON 정수는 크기에 따라 Integer, Long, BigInteger로 읽힘) */
    private static boolean isPositiveLong(Object value) {
        return switch (value) {
            case Integer n -> n > 0;
            case Long n -> n > 0;
            case java.math.BigInteger n -> n.signum() > 0 && n.bitLength() <= 63;
            case null, default -> false;
        };
    }

    private <T> T call(Supplier<T> request) {
        if (!configured) {
            log.error("NORMALIZATION_API_BASE_URL이 설정되지 않아 정규화 서버를 부를 수 없음");
            throw new ApiException(ErrorStatus.INTERNAL_SERVER_ERROR);
        }
        try {
            T body = request.get();
            if (body == null) {
                log.warn("정규화 서버 응답 본문이 비어 있음");
                throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
            }
            return body;
        } catch (RestClientResponseException e) {
            throw new ApiException(isAliasConflict(e)
                    ? ErrorStatus.REVIEW_ALIAS_CONFLICT
                    : toErrorStatus(e.getStatusCode().value()));
        } catch (ResourceAccessException e) {
            // 메시지에 요청 경로, 쿼리(person_id)가 들어가서 원인 종류만 남김
            log.warn("정규화 서버 호출 실패: {}", e.getMostSpecificCause().getClass().getSimpleName());
            throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
        } catch (RestClientException e) {
            log.warn("정규화 서버 응답을 읽지 못함: {}", e.getClass().getSimpleName());
            throw new ApiException(ErrorStatus.REVIEW_UPSTREAM_FAILED);
        }
    }

    private static boolean isAliasConflict(RestClientResponseException error) {
        if (error.getStatusCode().value() != 409) return false;
        try {
            UpstreamError body = error.getResponseBodyAs(UpstreamError.class);
            return body != null && body.detail() != null && "ALIAS_CONFLICT".equals(body.detail().path("code").asString());
        } catch (RuntimeException ignored) {
            // 이전 정규화 서버와 형식이 다른 오류는 기존 HTTP 상태 변환을 사용한다.
            return false;
        }
    }

    private record UpstreamError(JsonNode detail) {
    }

    /**
     * FastAPI는 HTTPException(detail 문자열) 또는 입력 검증 422(detail 배열)로 응답함. 오류 키가 따로 없어서 상태 코드로 나눔.
     * detail 문구는 화면에 그대로 안 내보냄 (내부 메시지)
     */
    private ErrorStatus toErrorStatus(int status) {
        return switch (status) {
            case 404 -> ErrorStatus.REVIEW_NOT_FOUND;
            case 409 -> ErrorStatus.REVIEW_CONFLICT;
            case 422 -> ErrorStatus.REVIEW_INVALID;
            case 502, 503, 504 -> ErrorStatus.REVIEW_UPSTREAM_FAILED;
            default -> {
                log.error("정규화 서버 오류 status={}", status);
                yield ErrorStatus.INTERNAL_SERVER_ERROR;
            }
        };
    }
}
