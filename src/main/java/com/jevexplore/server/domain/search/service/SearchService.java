package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.ResultQuery;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * userId를 같이 넘겨서 에이전트가 세션 주인을 확인함 (남의 sessionId로 이어서 검색 못 하게).
 * 질문이 받아들여지면(ready, ask) 질문 기록을 남김 (#81). end(검색할 수 없는 질문)는 안 남김.
 * 어느 기록에 붙일지는 서버가 에이전트 sessionId로 정함 (SearchSessionHistoryRepository)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final String READY = "ready";
    private static final String ASK = "ask";

    private final SearchAgentClient searchAgentClient;
    private final QuestionHistoryService questionHistoryService;
    private final SearchSessionHistoryRepository sessionHistory;

    public SearchResponse sendQuestion(String userId, SearchQuestionRequest request) {
        UUID user = UUID.fromString(userId);
        // 에이전트를 기다리는 동안 TTL이 끝나지 않게 연결은 먼저 읽어 둠. 소유권·숨김·단계는 쓸 때 SQL에서 다시 봄
        Optional<HistoryLink> previous = Optional.empty();
        boolean linkUnknown = false;
        try {
            previous = sessionHistory.find(request.previousSessionId(), user);
        } catch (DataAccessException e) {
            // 연결이 있는지 모르는 상태. 에이전트 응답 뒤 한 번 더 봄
            log.warn("질문 기록 연결 조회 실패: {}", e.getClass().getSimpleName());
            linkUnknown = true;
        }
        AgentSearchResponse agent = searchAgentClient.sendQuestion(request.question(), request.previousSessionId(), userId);
        SearchResponse response = SearchResponse.from(agent);
        if (!READY.equals(response.status()) && !ASK.equals(response.status())) {
            return response;
        }
        if (linkUnknown) {
            // 그사이 Redis가 돌아왔으면 평소처럼. 또 실패하면 새 기록을 만들면 이어 묻기가 갈라지니 기록 없이 결과만
            Optional<Optional<HistoryLink>> retried = findAgain(request.previousSessionId(), user);
            if (retried.isEmpty()) {
                return response;
            }
            previous = retried.get();
        }
        // 이어 묻기면 앞 세션의 기록 그 단계에 붙임. 모르는 세션(TTL 지남 등)이거나 그 기록을 지웠으면 새 기록.
        // 기록 저장이 실패해도 검색은 이미 됐으니 결과는 historyId 없이 그대로 줌
        Optional<HistoryLink> recorded;
        try {
            recorded = questionHistoryService.recordQuestion(user, previous.orElse(null), request.question(),
                    READY.equals(response.status()), resultCount(response), resultQuery(agent));
        } catch (DataAccessException e) {
            log.warn("질문 기록 저장 실패: {}", e.getClass().getSimpleName());
            // 이 단계가 기록에 없으니 이 세션에서 더 이어 물어도 그 기록에 안 붙게 (붙이면 중간 질문이 빠진 채 쌓임)
            previous.ifPresent(link -> remember(response, user, link.detached()));
            return response;
        }
        if (recorded.isEmpty()) {
            // 다른 탭이 먼저 이어 물었거나 이미 떨어진 세션. 기록에 안 섞고 이후도 안 붙게
            previous.ifPresent(link -> remember(response, user, link.detached()));
            return response;
        }
        remember(response, user, recorded.get());
        return response.withHistoryId(recorded.get().historyId());
    }

    public SearchResponse sendAnswers(String userId, SearchAnswerRequest request) {
        UUID user = UUID.fromString(userId);
        Optional<HistoryLink> link = Optional.empty();
        boolean linkUnknown = false;
        try {
            link = sessionHistory.find(request.sessionId(), user);
        } catch (DataAccessException e) {
            log.warn("되묻기 질문 기록 연결 조회 실패: {}", e.getClass().getSimpleName());
            linkUnknown = true;
        }
        AgentSearchResponse agent = searchAgentClient.sendAnswers(request.sessionId(), request.answers(), userId);
        SearchResponse response = SearchResponse.from(agent);
        if (!READY.equals(response.status()) && !ASK.equals(response.status())) {
            return response;
        }
        if (linkUnknown) {
            // 또 실패하면 어느 기록인지 모르니 기록 없이 결과만 (아래 isEmpty 경로)
            link = findAgain(request.sessionId(), user).orElse(Optional.empty());
        }
        if (link.isEmpty()) {
            return response;
        }
        // ready면 결과 인원·쿼리를 남김 (인원을 모르는 모양이면 null로 덮어서 앞 단계 인원이 안 남게).
        // 지운 기록이거나 단계가 안 맞으면(다른 탭이 먼저 이어 물음) ID를 안 붙이고 이후도 안 붙게.
        // 기록 처리가 실패해도 에이전트는 이미 답을 처리했으니 결과는 그대로 줌 (같은 답을 다시 보내면 SEARCH4041일 수 있음)
        HistoryLink current = link.get();
        boolean applied;
        try {
            applied = READY.equals(response.status())
                    ? questionHistoryService.recordResult(user, current, resultCount(response), resultQuery(agent))
                    : questionHistoryService.isCurrent(user, current);
        } catch (DataAccessException e) {
            log.warn("되묻기 질문 기록 처리 실패: {}", e.getClass().getSimpleName());
            remember(response, user, current.detached());
            return response;
        }
        if (!applied) {
            remember(response, user, current.detached());
            return response;
        }
        remember(response, user, current);
        return response.withHistoryId(current.historyId());
    }

    /**
     * 저장된 기록의 결과 다시 열기 (#81). 저장된 쿼리로 에이전트가 결과를 다시 만들고 새 sessionId를 줌.
     * 그 세션도 이 기록의 마지막 단계에 이어 둬서, 다시 연 결과에서 이어 물으면 같은 기록에 붙음.
     * ready에 새 sessionId가 없으면 이어 물을 수 없는 응답이라 502, 세션 연결을 못 남기면 503
     */
    public SearchResponse reopen(String userId, UUID historyId) {
        UUID user = UUID.fromString(userId);
        StoredQuery stored = questionHistoryService.replayableQuery(user, historyId);
        SearchResponse response = SearchResponse.from(
                searchAgentClient.replay(stored.questions(), stored.cypher(), stored.cypherParams(), userId));
        if (!READY.equals(response.status()) || response.sessionId() == null || response.sessionId().isBlank()) {
            log.warn("검색 에이전트 다시 열기 응답이 ready·session_id 형식이 아님");
            throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        }
        // 연결을 못 남기면 이 화면에서 이어 물을 때 새 기록이 생겨서, 다시 연 결과를 주지 않고 다시 시도하게 함
        if (!sessionHistory.save(response.sessionId(), user, new HistoryLink(historyId, stored.lastStep()))) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_LINK_UNAVAILABLE);
        }
        return response.withHistoryId(historyId);
    }

    /** 결과를 만든 쿼리 (에이전트가 안 주면 둘 다 null → '' 저장, 다시 열기 불가) */
    private static ResultQuery resultQuery(AgentSearchResponse agent) {
        return new ResultQuery(agent.cypher(), agent.cypherParams());
    }

    /** 처음 조회가 실패했을 때 에이전트 응답 뒤 한 번 더. 또 실패하면 empty (연결이 없다는 뜻의 Optional.empty()와 구분) */
    private Optional<Optional<HistoryLink>> findAgain(String sessionId, UUID userId) {
        try {
            return Optional.of(sessionHistory.find(sessionId, userId));
        } catch (DataAccessException e) {
            log.warn("질문 기록 연결 다시 조회도 실패: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 새로 받은 sessionId로 다음 이어 묻기·답이 같은 기록 그 단계를 찾게 */
    private void remember(SearchResponse response, UUID userId, HistoryLink link) {
        if (response.sessionId() != null) {
            sessionHistory.save(response.sessionId(), userId, link);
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
        Object value = switch (String.valueOf(response.shape().get("type"))) {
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

    private static Map<String, Object> firstRow(SearchResponse response) {
        // rows: [null]도 빈 배열처럼 (결과 인원만 null)
        if (response.rows() == null || response.rows().isEmpty() || response.rows().get(0) == null) {
            return Map.of();
        }
        return response.rows().get(0);
    }
}
