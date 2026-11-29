package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.AgentSearchResponse;
import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.repository.SearchSessionHistoryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
    void 이어_묻기_기록_저장이_실패해도_새_세션은_앞_기록에_이어_둔다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(historyId));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(historyId), eq("이어서"), anyBoolean(), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isNull();
        verify(sessions).save("s-2", user, historyId);
    }

    @Test
    void 되묻기_답_기록_처리가_실패해도_새_세션은_그_기록에_이어_둔다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user)).thenReturn(Optional.of(historyId));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordResult(eq(user), eq(historyId), any(), any()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        SearchResponse response = service.sendAnswers(user.toString(),
                new SearchAnswerRequest("s-1", Map.of("q1", List.of(0))));

        assertThat(response.historyId()).isNull();
        verify(sessions).save("s-2", user, historyId);
    }

    @Test
    void 연결_조회가_잠깐_실패해도_에이전트_응답_뒤_다시_찾으면_앞_기록에_붙인다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user))
                .thenThrow(new DataAccessResourceFailureException("redis down"))
                .thenReturn(Optional.of(historyId));
        when(agent.sendQuestion(eq("이어서"), eq("s-1"), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordQuestion(eq(user), eq(historyId), eq("이어서"), anyBoolean(), any(), any())).thenReturn(historyId);

        SearchResponse response = service.sendQuestion(user.toString(), new SearchQuestionRequest("이어서", "s-1"));

        assertThat(response.historyId()).isEqualTo(historyId);
        verify(sessions).save("s-2", user, historyId);
    }

    @Test
    void 되묻기_답_연결_조회가_잠깐_실패해도_다시_찾으면_그_기록에_남긴다() {
        UUID historyId = UUID.randomUUID();
        when(sessions.find("s-1", user))
                .thenThrow(new DataAccessResourceFailureException("redis down"))
                .thenReturn(Optional.of(historyId));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordResult(eq(user), eq(historyId), any(), any())).thenReturn(true);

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
        when(sessions.find("s-1", user)).thenReturn(Optional.of(historyId));
        when(agent.sendAnswers(eq("s-1"), any(), eq(user.toString()))).thenReturn(ready("s-2"));
        when(histories.recordResult(eq(user), eq(historyId), any(), any())).thenReturn(true);

        SearchResponse response = service.sendAnswers(user.toString(),
                new SearchAnswerRequest("s-1", Map.of("q1", List.of(0))));

        assertThat(response.historyId()).isEqualTo(historyId);
        var order = inOrder(sessions, agent);
        order.verify(sessions).find("s-1", user);
        order.verify(agent).sendAnswers(eq("s-1"), any(), eq(user.toString()));
    }

    private static AgentSearchResponse ready(String sessionId) {
        return new AgentSearchResponse("ready", sessionId, List.of(), null, Map.of("type", "find"), 1L, List.of(),
                null, null, null, null, null, null, null);
    }
}
