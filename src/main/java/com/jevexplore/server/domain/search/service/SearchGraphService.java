package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.GraphQueryRequest;
import com.jevexplore.server.domain.search.support.CamelCaseKeys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * 그래프 화면용 조회 (docs/search-agent-api.md 4~6절). 에이전트 응답 키만 camelCase로 바꿔서 그대로 넘김.
 * 응답 모양이 아직 graphdb 쪽에서 확정 전이라 DTO로 고정하지 않음. 확정되면 record로 바꿀 예정.
 * 인사 정보(사번, 팀, 등급)는 RDB에 칸이 없어서 아직 안 붙임
 */
@Service
@RequiredArgsConstructor
public class SearchGraphService {

    private final SearchAgentClient searchAgentClient;

    public Map<String, Object> neighbors(String userId, String nodeId, int limit) {
        return CamelCaseKeys.convertMap(searchAgentClient.neighbors(nodeId, limit, userId));
    }

    public Map<String, Object> query(String userId, GraphQueryRequest request) {
        return CamelCaseKeys.convertMap(searchAgentClient.queryGraph(request.sessionId(), request.question(),
                request.resultPeople(), request.excludedOrEmpty(), userId));
    }

    public Map<String, Object> personProjects(String userId, String personId, String sessionId, String businessCode) {
        return CamelCaseKeys.convertMap(searchAgentClient.personProjects(personId, sessionId, businessCode, userId));
    }
}
