package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * userId를 같이 넘겨서 에이전트가 세션 주인을 확인함 (남의 sessionId로 이어서 검색 못 하게).
 * 질문이 받아들여지면(ready, ask) 질문 기록을 남김 (#81). end(검색할 수 없는 질문)는 안 남김
 */
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final String READY = "ready";
    private static final String ASK = "ask";

    private final SearchAgentClient searchAgentClient;
    private final QuestionHistoryService questionHistoryService;
    private final QuestionHistoryRepository questionHistoryRepository;

    public SearchResponse sendQuestion(String userId, SearchQuestionRequest request) {
        UUID user = UUID.fromString(userId);
        // 남의 기록이나 지운 기록에 이어 붙이려 하면 에이전트를 부르기 전에 막음
        requireOwnHistory(request.historyId(), user);
        SearchResponse response = SearchResponse.from(
                searchAgentClient.sendQuestion(request.question(), request.previousSessionId(), userId));
        if (!READY.equals(response.status()) && !ASK.equals(response.status())) {
            return response;
        }
        UUID historyId = questionHistoryService.recordQuestion(user, request.historyId(), request.question(),
                READY.equals(response.status()), resultCount(response));
        return response.withHistoryId(historyId);
    }

    public SearchResponse sendAnswers(String userId, SearchAnswerRequest request) {
        UUID user = UUID.fromString(userId);
        requireOwnHistory(request.historyId(), user);
        SearchResponse response = SearchResponse.from(
                searchAgentClient.sendAnswers(request.sessionId(), request.answers(), userId));
        if (request.historyId() == null) {
            return response;
        }
        if (READY.equals(response.status())) {
            // 인원을 모르는 모양(group_count)이면 null로 바꿔서 앞 단계 인원이 남지 않게
            questionHistoryService.recordResult(user, request.historyId(), resultCount(response));
        }
        return response.withHistoryId(request.historyId());
    }

    private void requireOwnHistory(UUID historyId, UUID userId) {
        if (historyId != null && questionHistoryRepository.findVisible(historyId, userId).isEmpty()) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
    }

    /**
     * ready의 결과 인원 (docs/search-agent-api.md 2-1). total은 결과 '행' 수라 모양마다 다르게 읽음
     * - find, top_n: total (사람 수)
     * - count: rows[0].value, aggregate: rows[0].people (둘 다 total은 늘 1)
     * - group_count: 전체 인원을 알 수 없어서 null
     */
    static Integer resultCount(SearchResponse response) {
        if (!READY.equals(response.status()) || response.shape() == null) {
            return null;
        }
        Object type = response.shape().get("type");
        Object value = switch (String.valueOf(type)) {
            case "find", "top_n" -> response.total();
            case "count" -> firstRow(response).get("value");
            case "aggregate" -> firstRow(response).get("people");
            default -> null;
        };
        if (!(value instanceof Number number)) {
            return null;
        }
        return (int) Math.min(Math.max(number.longValue(), 0), Integer.MAX_VALUE);
    }

    private static java.util.Map<String, Object> firstRow(SearchResponse response) {
        return response.rows() == null || response.rows().isEmpty() ? java.util.Map.of() : response.rows().get(0);
    }
}
