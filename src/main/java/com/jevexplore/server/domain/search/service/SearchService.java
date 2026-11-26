package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** userId를 같이 넘겨서 에이전트가 세션 주인을 확인함 (남의 sessionId로 이어서 검색 못 하게) */
@Service
@RequiredArgsConstructor
public class SearchService {

    private final SearchAgentClient searchAgentClient;

    public SearchResponse sendQuestion(String userId, SearchQuestionRequest request) {
        return SearchResponse.from(
                searchAgentClient.sendQuestion(request.question(), request.previousSessionId(), userId));
    }

    public SearchResponse sendAnswers(String userId, SearchAnswerRequest request) {
        return SearchResponse.from(
                searchAgentClient.sendAnswers(request.sessionId(), request.answers(), userId));
    }
}
