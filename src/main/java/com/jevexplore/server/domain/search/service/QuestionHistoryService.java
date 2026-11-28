package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.dto.QuestionHistoryListResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryUpdateRequest;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** 내 질문 기록. 남의 기록이나 지운 기록은 없는 것과 같게 404 SEARCH4043 */
@Service
@RequiredArgsConstructor
public class QuestionHistoryService {

    /** 사이드바·최근 검색에 한 번에 보이는 최대 개수 */
    static final int LIST_LIMIT = 100;

    private final QuestionHistoryRepository repository;

    public QuestionHistoryListResponse list(UUID userId) {
        return new QuestionHistoryListResponse(repository.findVisible(userId, LIST_LIMIT).stream()
                .map(QuestionHistoryResponse::from)
                .toList());
    }

    public QuestionHistoryResponse update(UUID userId, UUID historyId, QuestionHistoryUpdateRequest request) {
        String title = request.trimmedTitle();
        boolean clearTitle = title != null && title.isEmpty();
        int updated = repository.updateDisplay(historyId, userId, clearTitle ? null : title, clearTitle, request.pinned());
        if (updated == 0) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
        return repository.findVisible(historyId, userId)
                .map(QuestionHistoryResponse::from)
                .orElseThrow(() -> new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND));
    }

    public void delete(UUID userId, UUID historyId) {
        if (repository.hide(historyId, userId) == 0) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
    }

    /** 검색 결과가 나왔을 때 기록 저장 (SearchService). 새 검색이면 새 기록, historyId가 있으면 거기 이어 붙임 */
    UUID recordQuestion(UUID userId, UUID historyId, String question, boolean ready, Integer resultCount) {
        if (historyId == null) {
            return repository.create(userId, question, resultCount);
        }
        if (repository.appendFollowup(historyId, userId, question, ready, resultCount) == 0) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
        return historyId;
    }

    /** 되묻기에 답해서 결과가 나왔을 때 */
    void recordResult(UUID userId, UUID historyId, Integer resultCount) {
        if (repository.updateResultCount(historyId, userId, resultCount) == 0) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
    }
}
