package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.HistoryLink;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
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
        when(histories.recordQuestion(eq(user), any(), eq("질문"), anyBoolean(), any(), any()))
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
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이어서"), anyBoolean(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isNull();
        verify(sessions).save("s-2", user, new HistoryLink(historyId, HistoryLink.DETACHED));
    }

    @Test
    void 되묻기_답_기록_처리가_실패하면_새_세션은_그_기록에_안_붙게_표시한다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordResult(eq(user), eq(link(historyId)), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendAnswers(user.toString(),
                new SearchAnswerRequest("s-1", Map.of("q1", List.of(0))));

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
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이어서"), anyBoolean(), any(), any()))
                .thenReturn(Optional.of(new HistoryLink(historyId, 2)));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isEqualTo(historyId);
        verify(sessions).save("s-2", user, new HistoryLink(historyId, 2));
    }

    @Test
    void 되묻기_답_연결_조회가_잠깐_실패해도_다시_찾으면_그_기록에_남긴다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user))
                .thenThrow(new DataAccessResourceFailureException("redis down"))
                .thenReturn(Optional.of(link(historyId)));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordResult(eq(user), eq(link(historyId)), any(), any())).thenReturn(true);

        SearchResponse response = service.sendAnswers(user.toString(),
                new SearchAnswerRequest("s-1", Map.of("q1", List.of(0))));

        assertThat(response.historyId()).isEqualTo(historyId);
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
    void 되묻기_답_연결_조회가_실패해도_결과는_준다() {
        when(sessions.find("s-1", user)).thenThrow(new DataAccessResourceFailureException("redis down"));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));

        SearchResponse response = service.sendAnswers(user.toString(),
                new SearchAnswerRequest("s-1", Map.of("q1", List.of(0))));

        assertThat(response.status()).isEqualTo("ready");
        assertThat(response.historyId()).isNull();
        verifyNoInteractions(histories);
    }

    @Test
    void 세션_연결은_에이전트를_부르기_전에_읽는다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordResult(eq(user), eq(link(historyId)), any(), any())).thenReturn(true);

        SearchResponse response = service.sendAnswers(user.toString(),
                new SearchAnswerRequest("s-1", Map.of("q1", List.of(0))));

        assertThat(response.historyId()).isEqualTo(historyId);
        var order = inOrder(sessions, agent);
        order.verify(sessions).find("s-1", user);
        order.verify(agent).sendAnswers(eq("s-1"), any(), eq(user.toString()));
    }

    @Test
    void 다른_탭이_먼저_이어_물어서_단계가_안_맞으면_기록에_안_섞고_이후도_안_붙게_표시한다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(link(historyId)));
        when(agent.sendQuestion(eq("이 중 PM"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(link(historyId)), eq("이 중 PM"), anyBoolean(), any(), any()))
                .thenReturn(Optional.empty());

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이 중 PM", "s-1"));

        assertThat(response.status()).isEqualTo("ready");
        assertThat(response.historyId()).isNull();
        verify(sessions).save("s-2", user, new HistoryLink(historyId, HistoryLink.DETACHED));
    }

    @Test
    void 다시_열기_응답이_ready가_아니거나_세션이_없으면_502() {
        UUID historyId = UUID.randomUUID();
        when(histories.replayableQuery(user, historyId)).thenReturn(
                new QuestionHistoryRepository.StoredQuery(List.of("질문"), "MATCH (p) RETURN p", Map.of(), 1));
        when(agent.replay(any(), any(), any(), eq(user.toString()))).thenReturn(ready(null));

        assertThatThrownBy(() -> service.reopen(user.toString(), historyId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorStatus())
                .isEqualTo(ErrorStatus.SEARCH_UPSTREAM_FAILED);
        verify(sessions, never()).save(any(), any(), any());
    }

    @Test
    void 다시_열기에서_세션_연결을_못_남기면_503() {
        UUID historyId = UUID.randomUUID();
        when(histories.replayableQuery(user, historyId)).thenReturn(
                new QuestionHistoryRepository.StoredQuery(List.of("질문"), "MATCH (p) RETURN p", Map.of(), 3));
        when(agent.replay(any(), any(), any(), eq(user.toString()))).thenReturn(ready("s-9"));
        when(sessions.save("s-9", user, new HistoryLink(historyId, 3))).thenReturn(false);

        assertThatThrownBy(() -> service.reopen(user.toString(), historyId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorStatus())
                .isEqualTo(ErrorStatus.SEARCH_HISTORY_LINK_UNAVAILABLE);
    }

    private static HistoryLink link(UUID historyId) {
        return new HistoryLink(historyId, 1);
    }

    private static AgentSearchResponse ready(String sessionId) {
        return new AgentSearchResponse("ready", sessionId, List.of(), null, Map.of("type", "find"), 1L, List.of(),
                null, null, null, null, null, null, null, null);
    }
}
