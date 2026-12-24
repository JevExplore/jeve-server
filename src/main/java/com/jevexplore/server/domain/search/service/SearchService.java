package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.client.SearchAgentClient.ReplayPeriod;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.HistoryStepResponse;
import com.jevexplore.server.domain.search.dto.SearchExamplesResponse;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchRefineRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.ResultQuery;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.SavedStep;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * userId를 같이 넘겨서 에이전트가 세션 주인을 확인함 (남의 sessionId로 이어서 검색 못 하게).
 * 질문이 받아들여지면(ready) 질문 기록을 남김 (#81). end(검색할 수 없는 질문)는 안 남김.
 * 어느 기록에 붙일지는 서버가 에이전트 sessionId로 정함 (SearchSessionHistoryRepository)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final String READY = "ready";

    private final SearchAgentClient searchAgentClient;
    private final QuestionHistoryService questionHistoryService;
    private final SearchSessionHistoryRepository sessionHistory;

    public SearchResponse sendQuestion(String userId, SearchQuestionRequest request) {
        return searchAndRecord(userId, request.previousSessionId(),
                () -> searchAgentClient.sendQuestion(request.question(), request.previousSessionId(), userId),
                agent -> request.question());
    }

    /**
     * 버튼으로 다시 검색 (조건 빼기, 더하기, 정렬 바꾸기. #180, #182). LLM은 안 부른다. 질문 기록에는 이어 물은 것과 같게 한 단계로 붙고,
     * 질문은 에이전트가 준 말("Kafka 조건 빼기", "이름순으로 보기")로 남긴다
     */
    public SearchResponse refine(String userId, SearchRefineRequest request) {
        return searchAndRecord(userId, request.sessionId(), () -> {
            AgentSearchResponse agent = searchAgentClient.refine(request, userId);
            if (!READY.equals(agent.status()) || !StringUtils.hasText(agent.question())) {
                log.warn("검색 에이전트 다시 검색 응답이 ready·question 형식이 아님");
                throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
            }
            return agent;
        }, AgentSearchResponse::question);
    }

    /** 검색 홈과 안내에 보여 줄 예시 질문. 에이전트가 아직 못 만들면 빈 목록 */
    public SearchExamplesResponse examples() {
        return SearchExamplesResponse.from(searchAgentClient.examples());
    }

    /** 에이전트로 검색하고 ready면 앞 세션(previousSessionId)의 기록에 붙임. question은 기록에 남길 질문 */
    private SearchResponse searchAndRecord(String userId, String previousSessionId, Supplier<AgentSearchResponse> search,
                                           Function<AgentSearchResponse, String> question) {
        UUID user = UUID.fromString(userId);
        // 에이전트를 기다리는 동안 TTL이 끝나지 않게 연결은 먼저 읽어 둠. 소유권·숨김·단계는 쓸 때 SQL에서 다시 봄
        Optional<HistoryLink> previous = Optional.empty();
        boolean linkUnknown = false;
        try {
            previous = sessionHistory.find(previousSessionId, user);
        } catch (DataAccessException e) {
            // 연결이 있는지 모르는 상태. 에이전트 응답 뒤 한 번 더 봄
            log.warn("질문 기록 연결 조회 실패: {}", e.getClass().getSimpleName());
            linkUnknown = true;
        }
        AgentSearchResponse agent = search.get();
        SearchResponse response = SearchResponse.from(agent);
        if (!READY.equals(response.status())) {
            return response;
        }
        if (linkUnknown) {
            // 그사이 Redis가 돌아왔으면 평소처럼. 또 실패하면 새 기록을 만들면 이어 묻기가 갈라지니 기록 없이 결과만
            Optional<Optional<HistoryLink>> retried = findAgain(previousSessionId, user);
            if (retried.isEmpty()) {
                return response;
            }
            previous = retried.get();
        }
        // 이어 묻기면 앞 세션의 기록 그 단계에 붙임. 모르는 세션(TTL 지남 등)이거나 그 기록을 지웠으면 새 기록.
        // 기록 저장이 실패해도 검색은 이미 됐으니 결과는 historyId 없이 그대로 줌
        Optional<HistoryLink> recorded;
        try {
            recorded = questionHistoryService.recordQuestion(user, previous.orElse(null), question.apply(agent),
                    resultCount(response), resultQuery(agent));
        } catch (DataAccessException e) {
            log.warn("질문 기록 저장 실패: {}", e.getClass().getSimpleName());
            // 이 단계가 기록에 없으니 이 세션에서 더 이어 물어도 그 기록에 안 붙게 (붙이면 중간 질문이 빠진 채 쌓임)
            previous.ifPresent(link -> remember(response, user, link.detached()));
            return response;
        }
        if (recorded.isEmpty()) {
            // 앞 질문을 저장 못 한 세션. 기록에 안 섞고 이후도 안 붙게
            previous.ifPresent(link -> remember(response, user, link.detached()));
            return response;
        }
        HistoryLink link = recorded.get();
        remember(response, user, link);
        return response.withHistoryId(link.historyId()).withSteps(savedSteps(user, link.historyId()), link.step());
    }

    /** 방금 저장한 기록의 전체 단계 (다른 탭에서 물은 것도 들어감). 못 읽으면 null. 검색과 저장은 이미 됐으니 결과는 그대로 줌 */
    private List<HistoryStepResponse> savedSteps(UUID userId, UUID historyId) {
        try {
            return describeSteps(questionHistoryService.storedQuery(userId, historyId), 0);
        } catch (DataAccessException | JacksonException | ApiException e) {
            log.warn("질문 기록 단계 조회 실패: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * 저장된 기록의 결과 다시 열기 (#81). 저장된 쿼리로 에이전트가 결과를 다시 만들고 새 sessionId를 줌.
     * 다시 연 단계에 세션을 연결한다. 여기서 이어 물으면 그 단계 다음으로 저장되고, 마지막 단계가 아니면 갈래가 된다(#184).
     * ready에 새 sessionId가 없으면 이어 물을 수 없는 응답이라 502, 세션 연결을 못 남기면 503.
     * questions는 처음 질문부터 갈래를 따라 이 단계까지 이어 물은 순서 (#145). 마지막 질문이 결과 제목
     */
    public SearchResponse reopen(String userId, UUID historyId, Integer requestedStep) {
        return reopen(userId, historyId, requestedStep, null);
    }

    /**
     * 기간을 골라 다시 열기 (#170). period가 있으면 에이전트가 그 기간 결과만 다시 만든다 (LLM은 안 부름).
     * 세션 연결은 다시 열기와 같고 질문 기록에 단계는 안 쌓인다. 기간을 넣을 수 없는 기록이면 409 SEARCH4092
     */
    public SearchResponse reopen(String userId, UUID historyId, Integer requestedStep, ReplayPeriod period) {
        UUID user = UUID.fromString(userId);
        StoredQuery stored = questionHistoryService.storedQuery(user, historyId);
        int step = requestedStep == null ? stored.lastStep() : requestedStep;
        if (step < 1 || step > stored.lastStep()) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        SavedStep saved = stored.step(step);
        Optional<String> cypher = replayCypher(saved);
        ErrorStatus notReplayable = ErrorStatus.SEARCH_HISTORY_NOT_REPLAYABLE;
        if (cypher.isEmpty()) {
            throw new ApiException(notReplayable, Map.of("selectedStep", step, "steps", describeSteps(stored, step)));
        }
        List<String> questions = stored.questionsTo(step);
        SearchResponse response;
        try {
            response = SearchResponse.from(searchAgentClient.replay(questions, cypher.get(), saved.cypherParams(), userId, period));
        } catch (ApiException error) {
            if (error.getErrorStatus() != notReplayable) throw error;
            throw new ApiException(notReplayable, Map.of("selectedStep", step, "steps", describeSteps(stored, step)));
        }
        if (!READY.equals(response.status()) || response.sessionId() == null || response.sessionId().isBlank()) {
            log.warn("검색 에이전트 다시 열기 응답이 ready·session_id 형식이 아님");
            throw new ApiException(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        }
        // 재현을 기다리는 사이 다른 탭에서 새 단계를 저장했을 수 있다.
        int latestStep = questionHistoryService.latestVisibleStep(user, historyId);
        StoredQuery current = latestStep == stored.lastStep()
                ? stored
                : questionHistoryService.storedQuery(user, historyId);
        // 연결을 못 남기면 이 화면에서 이어 물을 때 새 기록이 생겨서, 다시 연 결과를 주지 않고 다시 시도하게 함
        if (!sessionHistory.save(response.sessionId(), user, new HistoryLink(historyId, step))) {
            throw new ApiException(ErrorStatus.SEARCH_HISTORY_LINK_UNAVAILABLE);
        }
        return response.withHistoryId(historyId).withQuestions(questions).withSteps(describeSteps(current, 0), step);
    }

    private static List<HistoryStepResponse> describeSteps(StoredQuery stored, int failedStep) {
        return IntStream.rangeClosed(1, stored.lastStep()).mapToObj(number -> {
            SavedStep details = stored.step(number);
            return new HistoryStepResponse(number, stored.parentOf(number), stored.questions().get(number - 1),
                    details == null ? null : details.resultCount(),
                    details == null ? (number == 1 ? stored.createdAt() : null) : details.askedAt(),
                    number != failedStep && replayCypher(details).isPresent());
        }).toList();
    }

    private static Optional<String> replayCypher(SavedStep step) {
        return step == null ? Optional.empty() : SearchAgentClient.replayCypher(step.cypher(), step.cypherParams());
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

    /** 새로 받은 sessionId로 다음 이어 묻기가 같은 기록 그 단계를 찾게 */
    private void remember(SearchResponse response, UUID userId, HistoryLink link) {
        if (response.sessionId() != null) {
            sessionHistory.save(response.sessionId(), userId, link);
        }
    }

    /**
     * ready의 결과 인원 (docs/search-agent-api.md 2-1). total은 결과 '행' 수라 모양마다 다르게 읽음
     * - find, top_n: total (사람 수)
     * - count·value(Text2Cypher 인원 질문): rows[0].count, aggregate: rows[0].people (total은 늘 1)
     * - group_count: 전체 인원을 알 수 없어서 null
     */
    static Integer resultCount(SearchResponse response) {
        if (!READY.equals(response.status()) || response.shape() == null) {
            return null;
        }
        Object value = switch (String.valueOf(response.shape().get("type"))) {
            case "find", "top_n" -> response.total();
            // 에이전트 count 답은 rows [{count}] (cypher_conversion RETURN count(p) AS count).
            // Text2Cypher가 답한 인원 질문은 shape가 value이고 칸은 같은 count
            case "count", "value" -> firstRow(response).get("count");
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
