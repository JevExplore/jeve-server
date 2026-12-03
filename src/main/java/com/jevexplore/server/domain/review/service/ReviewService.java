package com.jevexplore.server.domain.review.service;

import com.jevexplore.server.domain.review.client.NormalizationApiClient;
import com.jevexplore.server.domain.review.dto.ChangeFilter;
import com.jevexplore.server.domain.review.dto.ReviewDecisionRequest;
import com.jevexplore.server.domain.review.dto.ReviewListResponse;
import com.jevexplore.server.domain.review.dto.ReviewOpenRequest;
import com.jevexplore.server.domain.review.repository.ActorNameRepository;
import com.jevexplore.server.domain.review.repository.PersonNameRepository;
import com.jevexplore.server.global.support.CamelCaseKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * User2 검토 카드 (#55). 정규화 서버를 중계만 함. 결정 저장, 참여 재계산, outbox는 정규화 서버 한 트랜잭션.
 * 요청은 snake_case로, 응답은 키만 camelCase로 바꿈
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final NormalizationApiClient normalizationApiClient;
    private final PersonNameRepository personNameRepository;
    private final ActorNameRepository actorNameRepository;

    /** q로 찾는 처리자 수 상한. 정규화 서버 q_actor 상한(50)과 같음 */
    private static final int QUERY_ACTOR_LIMIT = 50;

    public ReviewListResponse list(String personId, String status, int limit, int offset,
                                   List<String> branches, List<String> confidences) {
        NormalizationApiClient.ReviewPage page =
                normalizationApiClient.listReviews(personId, status, limit, offset, branches, confidences);
        return new ReviewListResponse(withNames(CamelCaseKeys.convertList(page.reviews())), page.totalCount());
    }

    public Map<String, Object> open(ReviewOpenRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("row_id", request.rowId());
        body.put("source_revision", request.sourceRevision());
        body.put("branch", request.branch());
        return withNames(CamelCaseKeys.convertMap(normalizationApiClient.openReview(body)));
    }

    /** actor는 로그인한 ADMIN의 userId. 화면이 보낸 값은 안 씀 */
    public Map<String, Object> decide(String actorId, long taskId, ReviewDecisionRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("action", request.action());
        body.put("decision_revision", request.decisionRevision());
        body.put("actor", actorId);
        body.put("register_alias", request.registerAliasOrFalse());
        // 선택 칸은 값이 있을 때만 보냄. 정규화 서버 기본값(생략)과 같게
        putIfPresent(body, "note", request.note());
        putIfPresent(body, "item_ids", request.itemIds());
        putIfPresent(body, "project_id", request.projectId());
        putIfPresent(body, "client_id", request.clientId());
        putIfPresent(body, "pre_hire", request.preHire());
        putIfPresent(body, "aliases", request.aliases() == null ? null : request.aliases().stream()
                .map(alias -> {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("text", alias.text());
                    entry.put("item_id", alias.itemId());
                    return entry;
                })
                .toList());
        Map<String, Object> decided = CamelCaseKeys.convertMap(normalizationApiClient.decide(taskId, body));
        log.info("검토 결정 actor={} taskId={} action={}", actorId, taskId, request.action());
        // 결정은 이미 저장된 뒤라 이름 조회(DB 커넥션 대기 포함)로 응답을 늦추지 않음. 늦어서 화면이 끊고 다시 보내면 409.
        // 화면은 결정 응답의 카드를 안 씀(목록을 다시 받음). 모양만 목록·열기와 같게 personName·actorName은 null
        return withName(decided, Map.of(), Map.of());
    }

    /** 관리자 홈 요약 중계 (#125) */
    public Map<String, Object> dashboardSummary(int top) {
        return CamelCaseKeys.convertMap(normalizationApiClient.dashboardSummary(top));
    }

    /**
     * 관리자 처리 내역 중계 (#125). changes 항목마다 personName·actorName을 한 번에 조회해 붙임.
     * 검색어가 있으면 처리자 이름도 찾을 수 있게 이름이 맞은 계정 userId를 같이 넘김 (#139)
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> listChanges(int limit, String before, ChangeFilter filter) {
        if (filter.q() != null) {
            filter = filter.withQueryActors(findActorIdsOrEmpty(filter.q()));
        }
        Map<String, Object> body = CamelCaseKeys.convertMap(normalizationApiClient.listChanges(limit, before, filter));
        List<Map<String, Object>> changes = (List<Map<String, Object>>) body.get("changes");
        Set<String> personIds = changes.stream()
                .map(entry -> entry.get("personId"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .collect(Collectors.toSet());
        Set<UUID> actorIds = changes.stream()
                .map(entry -> parseUuid(entry.get("actor")))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, String> personNames = findPersonNamesOrEmpty(personIds);
        Map<UUID, String> actorNames = findActorNamesOrEmpty(actorIds);

        for (Map<String, Object> entry : changes) {
            entry.put("personName", entry.get("personId") instanceof String id ? personNames.get(id) : null);
            UUID actorId = parseUuid(entry.get("actor"));
            entry.put("actorName", actorId != null ? actorNames.get(actorId) : null);
        }
        return body;
    }

    /**
     * 카드마다 personName(identity.person.person_name)과 lastDecision.actorName(auth.app_user.display_name).
     * 목록은 각각 한 번에 조회. 없거나 조회 실패면 null
     */
    private List<Map<String, Object>> withNames(List<Map<String, Object>> reviews) {
        Set<String> personIds = reviews.stream()
                .map(review -> review.get("personId"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .collect(Collectors.toSet());
        Set<UUID> actorIds = reviews.stream()
                .map(ReviewService::extractActorId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, String> personNames = findPersonNamesOrEmpty(personIds);
        Map<UUID, String> actorNames = findActorNamesOrEmpty(actorIds);
        return reviews.stream().map(review -> withName(review, personNames, actorNames)).toList();
    }

    private Map<String, Object> withNames(Map<String, Object> review) {
        Object personId = review.get("personId");
        Map<String, String> personNames = personId instanceof String id ? findPersonNamesOrEmpty(List.of(id)) : Map.of();
        UUID actorId = extractActorId(review);
        Map<UUID, String> actorNames = actorId != null ? findActorNamesOrEmpty(List.of(actorId)) : Map.of();
        return withName(review, personNames, actorNames);
    }

    /** 처리자 이름 검색은 보조라 조회가 실패하면 표기·코드 검색만 함 */
    private List<String> findActorIdsOrEmpty(String query) {
        try {
            return actorNameRepository.findIdsByName(query, QUERY_ACTOR_LIMIT);
        } catch (DataAccessException e) {
            log.warn("처리 내역 처리자 이름 검색 실패: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    /** 이름은 보조 정보라 조회가 실패해도 카드는 그대로 주고 personName만 null. 메시지에 SQL이 들어가서 종류만 남김 */
    private Map<String, String> findPersonNamesOrEmpty(Collection<String> personIds) {
        try {
            return personNameRepository.findNames(personIds);
        } catch (DataAccessException e) {
            log.warn("검토 카드 이름 조회 실패: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    /** 보낸 사람 이름도 보조 정보라 조회가 실패해도 카드는 그대로 주고 actorName만 null */
    private Map<UUID, String> findActorNamesOrEmpty(Collection<UUID> actorIds) {
        if (actorIds.isEmpty()) {
            return Map.of();
        }
        try {
            return actorNameRepository.findNames(actorIds);
        } catch (DataAccessException e) {
            log.warn("검토 카드 결정자 이름 조회 실패: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    private static Map<String, Object> withName(Map<String, Object> review,
                                                Map<String, String> personNames,
                                                Map<UUID, String> actorNames) {
        Map<String, Object> named = new LinkedHashMap<>(review);
        // 조회할 때처럼 문자열 personId만. 숫자 123과 "123"이 같은 이름을 받지 않게
        named.put("personName", review.get("personId") instanceof String id ? personNames.get(id) : null);
        Object lastDecision = review.get("lastDecision");
        if (lastDecision instanceof Map<?, ?> decisionMap) {
            Map<String, Object> namedDecision = new LinkedHashMap<>();
            decisionMap.forEach((k, v) -> namedDecision.put(String.valueOf(k), v));
            UUID actorId = parseUuid(decisionMap.get("actor"));
            namedDecision.put("actorName", actorId != null ? actorNames.get(actorId) : null);
            named.put("lastDecision", namedDecision);
        }
        return named;
    }

    private static UUID extractActorId(Map<String, Object> review) {
        Object lastDecision = review.get("lastDecision");
        if (!(lastDecision instanceof Map<?, ?> decisionMap)) {
            return null;
        }
        return parseUuid(decisionMap.get("actor"));
    }

    /** actor가 UUID가 아닌 값(예: system)이면 예외 없이 null */
    private static UUID parseUuid(Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(text.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
