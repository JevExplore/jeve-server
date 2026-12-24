package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.client.SearchAgentClient.ReplayPeriod;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.HistoryStepResponse;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.SavedStep;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 질문 기록이 검색 응답을 깨지 않는지, 세션 연결을 에이전트 호출 전에 읽는지 (#81) */
class SearchServiceTest {

    private final SearchAgentClient agent = mock(SearchAgentClient.class);
    private final QuestionHistoryService histories = mock(QuestionHistoryService.class);
    private final SearchSessionHistoryRepository sessions = mock(SearchSessionHistoryRepository.class);
    private final SearchService service = new SearchService(agent, histories, sessions);
    private final UUID user = UUID.randomUUID();

    @Test
    void 기록_저장이_실패해도_검색_결과는_historyId_없이_준다() {
        when(agent.sendQuestion(eq("질문"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), any(), eq("질문"), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("질문", null));

        assertThat(response.status()).isEqualTo("ready");
        assertThat(response.historyId()).isNull();
    }

    @Test
    void 이어_묻기_기록_저장이_실패하면_새_세션은_그_기록에_안_붙게_표시한다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이어서"), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isNull();
        verify(sessions).save("s-2", user, new HistoryLink(historyId, HistoryLink.DETACHED));
    }

    @Test
    void 연결_조회가_잠깐_실패해도_에이전트_응답_뒤_다시_찾으면_앞_기록에_붙인다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user))
                .thenThrow(new DataAccessResourceFailureException("redis down"))
                .thenReturn(Optional.of(link(historyId)));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이어서"), any(), any()))
                .thenReturn(Optional.of(new HistoryLink(historyId, 2)));
        when(histories.storedQuery(user, historyId)).thenReturn(
                new StoredQuery(List.of("처음", "이어서"), 2, null, Map.of(), Map.of(), null));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isEqualTo(historyId);
        assertThat(response.selectedStep()).isEqualTo(2);
        assertThat(response.steps()).extracting(HistoryStepResponse::parentStep).containsExactly(null, 1);
        verify(sessions).save("s-2", user, new HistoryLink(historyId, 2));
    }

    @Test
    void 이어_묻기_연결_조회가_실패하면_새_기록을_안_만들고_결과만_준다() {
        when(sessions.find("s-1", user)).thenThrow(new DataAccessResourceFailureException("redis down"));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.status()).isEqualTo("ready");
        assertThat(response.historyId()).isNull();
        verifyNoInteractions(histories);
        verify(sessions, never()).save(any(), any(), any());
    }

    @Test
    void 세션_연결은_에이전트를_부르기_전에_읽는다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이어서"), any(), any()))
                .thenReturn(Optional.of(new HistoryLink(historyId, 2)));
        // 저장한 뒤 단계 목록을 못 읽어도 결과와 단계 번호는 그대로 줌
        when(histories.storedQuery(user, historyId)).thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isEqualTo(historyId);
        assertThat(response.steps()).isNull();
        assertThat(response.selectedStep()).isEqualTo(2);
        assertThat(response.canFollowUp()).isTrue();
        var order = inOrder(sessions, agent);
        order.verify(sessions).find("s-1", user);
        order.verify(agent).sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()));
    }

    @Test
    void 질문_수와_단계_수가_안_맞는_기록이어도_검색_결과는_준다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이어서"), any(), any()))
                .thenReturn(Optional.of(new HistoryLink(historyId, 3)));
        when(histories.storedQuery(user, historyId)).thenReturn(
                new StoredQuery(List.of("처음", "이어서"), 3, null, Map.of(), Map.of(), null));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.status()).isEqualTo("ready");
        assertThat(response.historyId()).isEqualTo(historyId);
        assertThat(response.steps()).isNull();
        assertThat(response.selectedStep()).isEqualTo(3);
    }

    @Test
    void 앞_질문을_저장_못_한_세션이면_기록에_안_섞고_이후도_안_붙게_표시한다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendQuestion(eq("이 중 PM"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이 중 PM"), any(), any()))
                .thenReturn(Optional.empty());

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이 중 PM", "s-1"));

        assertThat(response.status()).isEqualTo("ready");
        assertThat(response.historyId()).isNull();
        verify(sessions).save("s-2", user, new HistoryLink(historyId, HistoryLink.DETACHED));
    }

    @Test
    void 갈라진_단계를_다시_열면_그_갈래의_질문만_에이전트에_넘긴다() {
        UUID historyId = UUID.randomUUID();
        SavedStep step = new SavedStep("MATCH (p) RETURN p", Map.of(), 1, null);
        // 1 → 2 → 3, 1 → 4 → 5
        StoredQuery stored = new StoredQuery(List.of("하나", "둘", "셋", "넷", "다섯"), 5, step,
                Map.of(1, step, 2, step, 3, step, 4, step), Map.of(4, 1), null);
        when(histories.storedQuery(user, historyId)).thenReturn(stored);
        when(histories.latestVisibleStep(user, historyId)).thenReturn(5);
        when(agent.replay(any(), any(), any(), eq(user.toString()), isNull())).thenReturn(ready("s-5"));
        when(sessions.save("s-5", user, new HistoryLink(historyId, 5))).thenReturn(true);

        SearchResponse response = service.reopen(user.toString(), historyId, null);

        assertThat(response.questions()).containsExactly("하나", "넷", "다섯");
        assertThat(response.steps()).extracting(HistoryStepResponse::parentStep).containsExactly(null, 1, 2, 1, 4);
        verify(agent).replay(List.of("하나", "넷", "다섯"), step.cypher(), step.cypherParams(), user.toString(), null);
        assertThat(stored.questionsTo(3)).containsExactly("하나", "둘", "셋");
    }

    @Test
    void 앞_단계_번호가_잘못_저장돼도_바로_앞_단계로_보고_멈춘다() {
        StoredQuery stored = new StoredQuery(List.of("하나", "둘", "셋"), 3, null, Map.of(), Map.of(1, 3, 2, 0, 3, 3), null);

        assertThat(stored.questionsTo(3)).containsExactly("하나", "둘", "셋");
        assertThat(stored.parentOf(1)).isNull();
    }

    @Test
    void 다시_열기_응답이_ready가_아니거나_세션이_없으면_502() {
        UUID historyId = UUID.randomUUID();
        when(histories.storedQuery(user, historyId)).thenReturn(
                new StoredQuery(List.of("질문"), 1,
                        new SavedStep("MATCH (p) RETURN p", Map.of(), null, null), Map.of(), Map.of(), null));
        when(agent.replay(any(), any(), any(), eq(user.toString()), isNull())).thenReturn(ready(null));

        assertThatThrownBy(() -> service.reopen(user.toString(), historyId, null))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorStatus())
                .isEqualTo(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        verify(sessions, never()).save(any(), any(), any());
    }

    @Test
    void 다시_열기에서_세션_연결을_못_남기면_503() {
        UUID historyId = UUID.randomUUID();
        when(histories.storedQuery(user, historyId)).thenReturn(
                new StoredQuery(List.of("질문", "질문2", "질문3"), 3,
                        new SavedStep("MATCH (p) RETURN p", Map.of(), null, null), Map.of(), Map.of(), null));
        when(agent.replay(any(), any(), any(), eq(user.toString()), isNull())).thenReturn(ready("s-9"));
        when(histories.latestVisibleStep(user, historyId)).thenReturn(3);
        when(sessions.save("s-9", user, new HistoryLink(historyId, 3))).thenReturn(false);

        assertThatThrownBy(() -> service.reopen(user.toString(), historyId, null))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorStatus())
                .isEqualTo(ErrorStatus.SEARCH_HISTORY_LINK_UNAVAILABLE);
    }

    @Test
    void 검색_재현_중_다른_탭이_새_단계를_저장하면_최신_목록을_주고_연_단계에서_이어_물을_수_있다() {
        UUID historyId = UUID.randomUUID();
        SavedStep step = new SavedStep("MATCH (p) RETURN p", Map.of(), 1, null);
        StoredQuery before = new StoredQuery(List.of("질문 1", "질문 2"), 2, step, Map.of(1, step), Map.of(), null);
        StoredQuery after = new StoredQuery(List.of("질문 1", "질문 2", "질문 3"), 3, step, Map.of(1, step, 2, step), Map.of(3, 1), null);
        when(histories.storedQuery(user, historyId)).thenReturn(before, after);
        when(histories.latestVisibleStep(user, historyId)).thenReturn(3);
        when(agent.replay(before.questions(), step.cypher(), step.cypherParams(), user.toString(), null)).thenReturn(ready("s-2"));
        HistoryLink selected = new HistoryLink(historyId, 2);
        when(sessions.save("s-2", user, selected)).thenReturn(true);

        SearchResponse response = service.reopen(user.toString(), historyId, null);

        assertThat(response.selectedStep()).isEqualTo(2);
        assertThat(response.questions()).containsExactly("질문 1", "질문 2");
        assertThat(response.steps()).extracting(detail -> detail.question()).containsExactly("질문 1", "질문 2", "질문 3");
        assertThat(response.steps()).extracting(HistoryStepResponse::parentStep).containsExactly(null, 1, 1);
        assertThat(response.canFollowUp()).isTrue();
        var order = inOrder(histories, agent, sessions);
        order.verify(histories).storedQuery(user, historyId);
        order.verify(agent).replay(before.questions(), step.cypher(), step.cypherParams(), user.toString(), null);
        order.verify(histories).latestVisibleStep(user, historyId);
        order.verify(histories).storedQuery(user, historyId);
        order.verify(sessions).save("s-2", user, selected);
    }

    @Test
    void 기간을_골라_다시_열면_그_기간을_에이전트에_넘기고_세션은_같은_단계에_잇는다() {
        UUID historyId = UUID.randomUUID();
        SavedStep step = new SavedStep("MATCH (p) RETURN p", Map.of(), 3, null);
        StoredQuery stored = new StoredQuery(List.of("신한은행 프론트"), 1, step, Map.of(), Map.of(), null);
        ReplayPeriod period = ReplayPeriod.of(LocalDate.of(2019, 1, 1), LocalDate.of(2020, 12, 31));
        when(histories.storedQuery(user, historyId)).thenReturn(stored);
        when(histories.latestVisibleStep(user, historyId)).thenReturn(1);
        when(agent.replay(stored.questions(), step.cypher(), step.cypherParams(), user.toString(), period)).thenReturn(ready("s-p"));
        when(sessions.save("s-p", user, new HistoryLink(historyId, 1))).thenReturn(true);

        SearchResponse response = service.reopen(user.toString(), historyId, null, period);

        assertThat(response.sessionId()).isEqualTo("s-p");
        assertThat(response.canFollowUp()).isTrue();
        assertThat(period).isEqualTo(new ReplayPeriod("2019-01-01", "2020-12-31"));
        verify(agent).replay(stored.questions(), step.cypher(), step.cypherParams(), user.toString(), period);
    }

    @Test
    void 기간을_넣을_수_없는_기록이면_SEARCH4092를_그대로_준다() {
        UUID historyId = UUID.randomUUID();
        SavedStep step = new SavedStep("MATCH (p) RETURN p", Map.of(), 3, null);
        when(histories.storedQuery(user, historyId)).thenReturn(new StoredQuery(List.of("질문"), 1, step, Map.of(), Map.of(), null));
        when(agent.replay(any(), any(), any(), eq(user.toString()), any()))
                .thenThrow(new ApiException(ErrorStatus.SEARCH_PERIOD_UNAVAILABLE));

        assertThatThrownBy(() -> service.reopen(user.toString(), historyId, null,
                ReplayPeriod.of(LocalDate.of(2019, 1, 1), LocalDate.of(2020, 12, 31))))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorStatus())
                .isEqualTo(ErrorStatus.SEARCH_PERIOD_UNAVAILABLE);
        verify(sessions, never()).save(any(), any(), any());
    }

    private static HistoryLink link(UUID historyId) {
        return new HistoryLink(historyId, 1);
    }

    private static AgentSearchResponse ready(String sessionId) {
        return new AgentSearchResponse("ready", sessionId, List.of(), null, null, null, Map.of("type", "find"), 1L, List.of(),
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
