package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.dto.QuestionHistoryListResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryUpdateRequest;
import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.ResultQuery;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;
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
     * 검색 결과가 나왔을 때 기록 저장 (SearchService). previous가 없으면 새 기록.
     * 있으면 그 단계에 이어 붙임 (마지막 단계가 아니면 갈래로, 거기서 이미 한 질문이면 그 단계의 결과만 바꿈). 그사이 지운 기록이면 새 기록 (검색은 이미 됐으니 실패로 주지 않음).
     * 앞 질문을 저장 못 한 세션이면 empty → 기록에 안 섞고 결과만
     */
    Optional<HistoryLink> recordQuestion(UUID userId, HistoryLink previous, String question,
                                         Integer resultCount, ResultQuery query) {
        if (previous != null) {
            Optional<Integer> step = repository.appendFollowup(previous.historyId(), userId, previous.step(), question,
                    resultCount, query);
            if (step.isPresent()) {
                return Optional.of(new HistoryLink(previous.historyId(), step.get()));
            }
            if (repository.findVisible(previous.historyId(), userId).isPresent()) {
                return Optional.empty();
            }
        }
        UUID historyId = repository.create(userId, question, resultCount, query);
        return Optional.of(new HistoryLink(historyId, 1));
    }

    int latestVisibleStep(UUID userId, UUID historyId) {
        return repository.findVisible(historyId, userId)
                .map(QuestionHistoryRepository.QuestionHistoryRow::lastStep)
                .orElseThrow(() -> new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND));
    }

    /** 내 기록의 단계별 쿼리. 없거나 남의 기록이면 404 SEARCH4043 */
    StoredQuery storedQuery(UUID userId, UUID historyId) {
        return repository.findStoredQuery(historyId, userId)
                .orElseThrow(() -> new ApiException(ErrorStatus.SEARCH_HISTORY_NOT_FOUND));
    }

}
