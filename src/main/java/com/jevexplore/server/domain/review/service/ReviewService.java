package com.jevexplore.server.domain.review.service;

import com.jevexplore.server.domain.review.client.NormalizationApiClient;
import com.jevexplore.server.domain.review.dto.ReviewDecisionRequest;
import com.jevexplore.server.domain.review.dto.ReviewListResponse;
import com.jevexplore.server.domain.review.dto.ReviewOpenRequest;
import com.jevexplore.server.global.support.CamelCaseKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * User2 검토 카드 (#55). 정규화 서버를 중계만 함. 결정 저장, 참여 재계산, outbox는 정규화 서버 한 트랜잭션.
 * 요청은 snake_case로, 응답은 키만 camelCase로 바꿈
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final NormalizationApiClient normalizationApiClient;

    public ReviewListResponse list(String personId, String status, int limit, int offset) {
        return new ReviewListResponse(
                CamelCaseKeys.convertList(normalizationApiClient.listReviews(personId, status, limit, offset)));
    }

    public Map<String, Object> open(ReviewOpenRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("row_id", request.rowId());
        body.put("source_revision", request.sourceRevision());
        body.put("branch", request.branch());
        return CamelCaseKeys.convertMap(normalizationApiClient.openReview(body));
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
        Map<String, Object> result = CamelCaseKeys.convertMap(normalizationApiClient.decide(taskId, body));
        log.info("검토 결정 actor={} taskId={} action={}", actorId, taskId, request.action());
        return result;
    }

    private static void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }
}
