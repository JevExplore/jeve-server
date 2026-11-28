package com.jevexplore.server.domain.review.service;

import com.jevexplore.server.domain.review.client.NormalizationApiClient;
import com.jevexplore.server.domain.review.dto.ReviewDecisionRequest;
import com.jevexplore.server.domain.review.dto.ReviewListResponse;
import com.jevexplore.server.domain.review.dto.ReviewOpenRequest;
import com.jevexplore.server.domain.review.repository.PersonNameRepository;
import com.jevexplore.server.global.support.CamelCaseKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    public ReviewListResponse list(String personId, String status, int limit, int offset) {
        return new ReviewListResponse(withPersonNames(
                CamelCaseKeys.convertList(normalizationApiClient.listReviews(personId, status, limit, offset))));
    }

    public Map<String, Object> open(ReviewOpenRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("row_id", request.rowId());
        body.put("source_revision", request.sourceRevision());
        body.put("branch", request.branch());
        return withPersonName(CamelCaseKeys.convertMap(normalizationApiClient.openReview(body)));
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
        // 화면은 결정 응답의 카드를 안 씀(목록을 다시 받음). 모양만 목록·열기와 같게 personName은 null
        return withName(decided, Map.of());
    }

    /**
     * 카드마다 personName (identity.person.person_name). 정규화 서버는 person_id만 줘서 화면 '사람' 칸에 쓰려고 붙임.
     * 목록은 한 번에 조회. 없는 사람이면 null
     */
    private List<Map<String, Object>> withPersonNames(List<Map<String, Object>> reviews) {
        Set<String> personIds = reviews.stream()
                .map(review -> review.get("personId"))
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .collect(Collectors.toSet());
        Map<String, String> names = findNamesOrEmpty(personIds);
        return reviews.stream().map(review -> withName(review, names)).toList();
    }

    private Map<String, Object> withPersonName(Map<String, Object> review) {
        Object personId = review.get("personId");
        Map<String, String> names = personId instanceof String id ? findNamesOrEmpty(List.of(id)) : Map.of();
        return withName(review, names);
    }

    /** 이름은 보조 정보라 조회가 실패해도 카드는 그대로 주고 personName만 null. 메시지에 SQL이 들어가서 종류만 남김 */
    private Map<String, String> findNamesOrEmpty(java.util.Collection<String> personIds) {
        try {
            return personNameRepository.findNames(personIds);
        } catch (DataAccessException e) {
            log.warn("검토 카드 이름 조회 실패: {}", e.getClass().getSimpleName());
            return Map.of();
        }
    }

    private static Map<String, Object> withName(Map<String, Object> review, Map<String, String> names) {
        Map<String, Object> named = new LinkedHashMap<>(review);
        // 조회할 때처럼 문자열 personId만. 숫자 123과 "123"이 같은 이름을 받지 않게
        named.put("personName", review.get("personId") instanceof String id ? names.get(id) : null);
        return named;
    }

    private static void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
