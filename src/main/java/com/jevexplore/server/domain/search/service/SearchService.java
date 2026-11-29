package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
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
        // 에이전트를 기다리는 동안 TTL이 끝나지 않게 연결은 먼저 읽어 둠. 소유권·숨김은 쓸 때 SQL에서 다시 봄
        Optional<UUID> previous = Optional.empty();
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
            Optional<Optional<UUID>> retried = findAgain(request.previousSessionId(), user);
            if (retried.isEmpty()) {
                return response;
            }
            previous = retried.get();
        }
        // 이어 묻기면 앞 세션의 기록에 붙임. 모르는 세션(TTL 지남 등)이거나 그 기록을 지웠으면 새 기록.
        // 기록 저장이 실패해도 검색은 이미 됐으니 결과는 historyId 없이 그대로 줌
        UUID historyId;
        try {
            historyId = questionHistoryService.recordQuestion(user, previous.orElse(null), request.question(),
                    READY.equals(response.status()), resultCount(response));
        } catch (DataAccessException e) {
            log.warn("질문 기록 저장 실패: {}", e.getClass().getSimpleName());
            // 이어 묻기였으면 새 세션도 앞 기록에 이어 둠 (DB가 돌아온 뒤 다음 질문이 새 기록으로 갈라지지 않게)
            previous.ifPresent(id -> remember(response, user, id));
            return response;
        }
        saveQuery(agent, user, historyId);
        remember(response, user, historyId);
        return response.withHistoryId(historyId);
    }

    public SearchResponse sendAnswers(String userId, SearchAnswerRequest request) {
        UUID user = UUID.fromString(userId);
        Optional<UUID> historyId = Optional.empty();
        boolean linkUnknown = false;
        try {
            historyId = sessionHistory.find(request.sessionId(), user);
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
            historyId = findAgain(request.sessionId(), user).orElse(Optional.empty());
        }
        if (historyId.isEmpty()) {
            return response;
        }
        // ready면 결과 인원을 남김 (인원을 모르는 모양이면 null로 덮어서 앞 단계 인원이 안 남게).
        // 그사이 지운 기록이면 ID를 안 붙임
        // 기록 처리가 실패해도 에이전트는 이미 답을 처리했으니 결과는 그대로 줌 (같은 답을 다시 보내면 SEARCH4041일 수 있음)
        boolean visible;
        try {
            visible = READY.equals(response.status())
                    ? questionHistoryService.recordResult(user, historyId.get(), resultCount(response))
                    : questionHistoryService.isVisible(user, historyId.get());
        } catch (DataAccessException e) {
            log.warn("되묻기 질문 기록 처리 실패: {}", e.getClass().getSimpleName());
            remember(response, user, historyId.get());
            return response;
        }
        if (!visible) {
            return response;
        }
        saveQuery(agent, user, historyId.get());
        remember(response, user, historyId.get());
        return response.withHistoryId(historyId.get());
    }

    /**
     * 저장된 기록의 결과 다시 열기 (#81). 저장된 쿼리로 에이전트가 결과를 다시 만들고 새 sessionId를 줌.
     * 그 세션도 이 기록에 이어 둬서, 다시 연 결과에서 이어 물으면 같은 기록에 붙음
     */
    public SearchResponse reopen(String userId, UUID historyId) {
        UUID user = UUID.fromString(userId);
        StoredQuery stored = questionHistoryService.replayableQuery(user, historyId);
        SearchResponse response = SearchResponse.from(
                searchAgentClient.replay(stored.questions(), stored.cypher(), stored.cypherParams(), userId));
        remember(response, user, historyId);
        return response.withHistoryId(historyId);
    }

    /** ready면 결과를 만든 쿼리를 남김. 실패해도 검색·기록은 이미 됐으니 다시 열기만 안 될 뿐이라 경고만 */
    private void saveQuery(AgentSearchResponse agent, UUID userId, UUID historyId) {
        if (!READY.equals(agent.status())) {
            return;
        }
        try {
            questionHistoryService.saveQuery(userId, historyId, agent.cypher(), agent.cypherParams());
        } catch (DataAccessException e) {
            log.warn("질문 기록 쿼리 저장 실패: {}", e.getClass().getSimpleName());
        }
    }

    /** 처음 조회가 실패했을 때 에이전트 응답 뒤 한 번 더. 또 실패하면 empty (연결이 없다는 뜻의 Optional.empty()와 구분) */
    private Optional<Optional<UUID>> findAgain(String sessionId, UUID userId) {
        try {
            return Optional.of(sessionHistory.find(sessionId, userId));
        } catch (DataAccessException e) {
            log.warn("질문 기록 연결 다시 조회도 실패: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** 새로 받은 sessionId로 다음 이어 묻기·답이 같은 기록을 찾게 */
    private void remember(SearchResponse response, UUID userId, UUID historyId) {
        if (response.sessionId() != null) {
            sessionHistory.save(response.sessionId(), userId, historyId);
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
