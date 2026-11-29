package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.dto.QuestionHistoryListResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryUpdateRequest;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;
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
        String title = request.title();
        boolean clearTitle = title != null && title.isEmpty();
        return repository.updateDisplay(historyId, userId, clearTitle ? null : title, clearTitle, request.pinned())
                .map(QuestionHistoryResponse::from)
                .orElseThrow(() -> new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND));
    }

    public void delete(UUID userId, UUID historyId) {
        if (repository.hide(historyId, userId) == 0) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND);
        }
    }

    /**
     * 검색 결과가 나왔을 때 기록 저장 (SearchService). previousHistoryId가 없으면 새 기록.
     * 있으면 거기 이어 붙이는데, 그사이 지운 기록이면 새 기록으로 (검색은 이미 됐으니 실패로 주지 않음)
     */
    UUID recordQuestion(UUID userId, UUID previousHistoryId, String question, boolean ready, Integer resultCount) {
        if (previousHistoryId != null
                && repository.appendFollowup(previousHistoryId, userId, question, ready, resultCount) > 0) {
            return previousHistoryId;
        }
        return repository.create(userId, question, resultCount);
    }

    /** 되묻기에 답해서 결과가 나왔을 때. 그사이 지운 기록이면 false */
    boolean recordResult(UUID userId, UUID historyId, Integer resultCount) {
        return repository.updateResultCount(historyId, userId, resultCount) > 0;
    }

    /** ready 결과를 만든 쿼리 (없으면 ''로) */
    void saveQuery(UUID userId, UUID historyId, String cypher, Map<String, Object> cypherParams) {
        repository.saveQuery(historyId, userId, cypher, cypherParams);
    }

    /** 결과를 다시 열 쿼리. 없거나 남의 기록이면 404 SEARCH4043, 저장된 쿼리가 없으면 409 SEARCH4091 */
    StoredQuery replayableQuery(UUID userId, UUID historyId) {
        StoredQuery stored = repository.findStoredQuery(historyId, userId)
                .orElseThrow(() -> new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND));
        if (!stored.replayable()) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_REPLAYABLE);
        }
        return stored;
    }

    /** 지우지 않은 내 기록인지 */
    boolean isVisible(UUID userId, UUID historyId) {
        return repository.findVisible(historyId, userId).isPresent();
    }
}
