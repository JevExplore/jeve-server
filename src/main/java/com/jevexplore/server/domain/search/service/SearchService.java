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
                resultCount(response));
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
        Integer count = resultCount(response);
        if (count != null) {
            questionHistoryService.recordResult(user, request.historyId(), count);
        }
        return response.withHistoryId(request.historyId());
    }

    private void requireOwnHistory(UUID historyId, UUID userId) {
        if (historyId != null && questionHistoryRepository.findVisible(historyId, userId).isEmpty()) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
    }

    /** ready일 때만 결과 인원. int 범위를 넘는 값은 없겠지만 넘으면 최댓값 */
    private static Integer resultCount(SearchResponse response) {
        if (!READY.equals(response.status()) || response.total() == null) {
            return null;
        }
        return (int) Math.min(Math.max(response.total(), 0), Integer.MAX_VALUE);
    }
}
