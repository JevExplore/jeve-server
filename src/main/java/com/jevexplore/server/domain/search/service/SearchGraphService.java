package com.jevexplore.server.domain.search.service;

import com.jevexplore.server.domain.search.client.SearchAgentClient;
import com.jevexplore.server.domain.search.dto.ComparePeopleRequest;
import com.jevexplore.server.domain.search.dto.GraphQueryRequest;
import com.jevexplore.server.domain.search.dto.SimilarPeopleRequest;
import com.jevexplore.server.domain.search.repository.PersonProfileRepository;
import com.jevexplore.server.domain.search.repository.PersonProfileRepository.PersonProfileData;
import com.jevexplore.server.global.support.CamelCaseKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * 그래프 화면용 조회 (docs/search-agent-api.md 4~6절). 에이전트 응답 키만 camelCase로 바꿔서 넘기고,
 * 인물 상세(/people/{personId})는 RDS identity.person + final.person_profile(자격증·전문활동·포상·AI 3줄 요약)을 함께 합쳐 반환한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchGraphService {

    private final SearchAgentClient searchAgentClient;
    private final PersonProfileRepository personProfileRepository;

    public Map<String, Object> neighbors(String userId, String nodeId, int limit) {
        return CamelCaseKeys.convertMap(searchAgentClient.neighbors(nodeId, limit, userId));
    }

    public Map<String, Object> query(String userId, GraphQueryRequest request) {
        return CamelCaseKeys.convertMap(searchAgentClient.queryGraph(request.sessionId(), request.question(),
                request.resultPeople(), request.excludedOrEmpty(), userId));
    }

    public Map<String, Object> similarPeople(String userId, String personId, SimilarPeopleRequest request) {
        return CamelCaseKeys.convertMap(searchAgentClient.similarPeople(personId, request.resultPeopleOrEmpty(), userId));
    }

    public Map<String, Object> comparePeople(String userId, ComparePeopleRequest request) {
        return CamelCaseKeys.convertMap(searchAgentClient.comparePeople(request.people(), userId));
    }

    public Map<String, Object> personProjects(String userId, String personId, String sessionId, String programCode) {
        Map<String, Object> base = CamelCaseKeys.convertMap(
                searchAgentClient.personProjects(personId, sessionId, programCode, userId));
        Map<String, Object> merged = new LinkedHashMap<>(base);

        Optional<PersonProfileData> profileOpt = findProfileSafely(personId);
        if (profileOpt.isPresent()) {
            PersonProfileData profile = profileOpt.get();
            if (profile.personName() != null) {
                merged.put("personName", profile.personName());
            }
            merged.put("startYear", profile.startYear());
            merged.put("axStartYear", profile.axStartYear());
            merged.put("careerYears", profile.careerYears());
            merged.put("profileAvailable", profile.profileAvailable());
            merged.put("summary", profile.summary());
            merged.put("summarySource", profile.summarySource());
            merged.put("summaryGeneratedAt", profile.summaryGeneratedAt());
            merged.put("certifications", profile.certifications());
            merged.put("expertActivities", profile.expertActivities());
            merged.put("awards", profile.awards());
            merged.put("topUsedSkills", profile.topUsedSkills());
            merged.computeIfPresent("skills", (key, items) -> orderByRank(items, profile.rankedSkills(), Function.identity()));
            merged.computeIfPresent("clients", (key, items) -> orderByRank(items, profile.rankedClientCodes(),
                    item -> item instanceof Map<?, ?> client ? client.get("code") : item));
            merged.put("primaryDomain", profile.primaryDomain());
            merged.put("currentTeam", findCurrentTeamSafely(personId));
        } else {
            merged.putIfAbsent("startYear", null);
            merged.putIfAbsent("axStartYear", null);
            merged.put("careerYears", null);
            merged.put("profileAvailable", false);
            merged.putIfAbsent("summary", null);
            merged.putIfAbsent("summarySource", null);
            merged.putIfAbsent("summaryGeneratedAt", null);
            merged.putIfAbsent("certifications", List.of());
            merged.putIfAbsent("expertActivities", List.of());
            merged.putIfAbsent("awards", List.of());
            merged.put("topUsedSkills", List.of());
            merged.put("primaryDomain", null);
            merged.put("currentTeam", null);
        }
        return merged;
    }

    private static Object orderByRank(Object value, List<String> orderedKeys, Function<Object, Object> key) {
        if (!(value instanceof List<?> items) || items.size() < 2 || orderedKeys.isEmpty()) {
            return value;
        }
        Map<String, Integer> ranks = new HashMap<>();
        for (int index = 0; index < orderedKeys.size(); index++) {
            ranks.putIfAbsent(orderedKeys.get(index), index);
        }
        List<Object> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingInt(item -> ranks.getOrDefault(key.apply(item), orderedKeys.size())));
        return sorted;
    }

    private String findCurrentTeamSafely(String personId) {
        try {
            return personProfileRepository.findCurrentTeam(personId);
        } catch (DataAccessException e) {
            log.warn("현재 부서 RDS 조회 실패: personId={}, type={}", personId, e.getClass().getSimpleName());
            return null;
        }
    }

    private Optional<PersonProfileData> findProfileSafely(String personId) {
        try {
            return personProfileRepository.findByPersonId(personId);
        } catch (DataAccessException e) {
            log.warn("인물 프로필 RDS 조회 실패 — 기본 그래프 이력 반환: personId={}, type={}",
                    personId, e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
