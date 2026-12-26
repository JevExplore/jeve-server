package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.search.dto.ComparePeopleRequest;
import com.jevexplore.server.domain.search.dto.GraphQueryRequest;
import com.jevexplore.server.domain.search.dto.SimilarPeopleRequest;
import com.jevexplore.server.domain.search.service.SearchGraphService;
import com.jevexplore.server.domain.search.support.SearchIds;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 검색 결과 그래프에서 쓰는 조회. 검색 에이전트를 내부로 부르고 키만 camelCase로 바꿈 */
@Tag(name = "검색 그래프", description = "노드 이웃, 그래프에서 다시 묻기, 인물 프로젝트 이력")
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class SearchGraphController {

    private final SearchGraphService searchGraphService;

    @Operation(summary = "노드 이웃",
            description = "그 노드와 바로 이어진 노드, 관계. result는 {nodes, edges, total, truncated}. limit 1~200(기본 50), total은 전체 이웃 수. "
                    + "실패: 400 COMMON400, 404 SEARCH4042(그래프에 없는 노드), 502 SEARCH5021")
    @GetMapping("/graph/nodes/{nodeId}/neighbors")
    public ApiResponse<Map<String, Object>> neighbors(
            @PathVariable @Pattern(regexp = SearchIds.PATTERN) String nodeId,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            Authentication authentication) {
        return ApiResponse.onSuccess(searchGraphService.neighbors(authentication.getName(), nodeId, limit));
    }

    @Operation(summary = "그래프에서 다시 묻기",
            description = "결과 그래프 위에서 관계 질문. result는 {scope, notes, items, evidence}. "
                    + "scope는 result(지금 결과 인물 안에서) 또는 all(그래프 전체), notes는 해석 안내, "
                    + "items는 {personId, label, inResult, edgeIds?} 배열 (label은 \"이성진 — React 보유\"처럼 인물과 까닭 한 줄, "
                    + "inResult는 요청 resultPeople에 있던 사람인지, edgeIds는 답 근거 선 ID 목록), evidence는 근거 그래프 {nodes, edges}. "
                    + "실패: 400 COMMON400, 404 SEARCH4041(없거나 남의 세션), 502 SEARCH5021")
    @PostMapping("/graph/query")
    public ApiResponse<Map<String, Object>> query(@Valid @RequestBody GraphQueryRequest request,
                                                  Authentication authentication) {
        return ApiResponse.onSuccess(searchGraphService.query(authentication.getName(), request));
    }

    @Operation(summary = "인물 상세 및 프로젝트 이력",
            description = "인물 상세 모달. Neo4j 프로젝트 이력(programProjects, history, clients, skills)에 "
                    + "RDS identity.person·final.person_profile(personName, startYear, axStartYear, careerYears, profileAvailable, summary, "
                    + "summaryGeneratedAt, certifications, expertActivities, awards)을 합쳐 반환. "
                    + "summarySource는 요약을 만든 방법(ai, rule. 요약이 없으면 null). "
                    + "programCode를 주면 그 사업 프로젝트를 따로 묶음(programProjects). "
                    + "currentTeam은 현재 부서, topUsedSkills는 사용 프로젝트 수 상위 기술 최대 5개, "
                    + "primaryDomain은 입사 후 프로젝트 수 상위 산업 분야(name, projectCount). "
                    + "busy는 지금 하는 일(\"2027-03까지 투입 예정\", 없으면 null), currentProjects는 지금 하는 프로젝트 이름, "
                    + "nextStart는 다음 일이 시작하는 달. 셋 다 검색 에이전트가 이력을 아직 못 읽었으면 빠짐. "
                    + "sessionId는 선택이며 주면 세션 소유자를 확인함. 실패: 400 COMMON400, 404 SEARCH4042(없는 사람), "
                    + "404 SEARCH4041(없거나 남의 세션), 502 SEARCH5021")
    @GetMapping("/people/{personId}")
    public ApiResponse<Map<String, Object>> personProjects(
            @PathVariable @Pattern(regexp = SearchIds.PATTERN) String personId,
            // 빈 값(?programCode=)도 안 보낸 것과 같게. 값이 있으면 id 형식만
            @RequestParam(defaultValue = "") @Size(max = 100) String sessionId,
            @RequestParam(defaultValue = "") @Pattern(regexp = SearchIds.OPTIONAL_PATTERN) String programCode,
            Authentication authentication) {
        return ApiResponse.onSuccess(
                searchGraphService.personProjects(authentication.getName(), personId, sessionId, programCode));
    }

    @Operation(summary = "비슷한 인재",
            description = "경력이 비슷한 사람 5명까지. result는 {people: [{personId, name, inResult, busy, overlap}]}. inResult는 요청 resultPeople에 있던 사람인지로 "
                    + "이 사람들이 먼저 옴. busy는 지금 하는 일(\"2027-03까지 투입 예정\", 없으면 null), overlap은 겹치는 것 [{kind: role | tech | client | domain, names}]. "
                    + "실패: 400 COMMON400, 404 SEARCH4042(없는 사람), 502 SEARCH5021")
    @PostMapping("/people/{personId}/similar")
    public ApiResponse<Map<String, Object>> similarPeople(
            @PathVariable @Pattern(regexp = SearchIds.PATTERN) String personId,
            @Valid @RequestBody SimilarPeopleRequest request,
            Authentication authentication) {
        return ApiResponse.onSuccess(searchGraphService.similarPeople(authentication.getName(), personId, request));
    }

    @Operation(summary = "여러 인물 비교",
            description = "고른 사람 2~5명이 무엇을 얼마나 했는지. result는 {people: [{personId, name, busy, projects}], together: [{people, months, total, projects}], "
                    + "kinds: [{kind: role | tech | client | domain, total, rows: [{name, cells}]}]}. cells는 people과 같은 순서이고 안 해 본 것은 null. "
                    + "칸은 {months, ongoing, last, level}: 개월 수(보유로만 등록한 기술이면 null), 지금 하는 중인지, 마지막 달(\"2026-03\", 모르면 null), 기술 숙련도. "
                    + "together는 같은 프로젝트에 참여한 두 사람과 겹친 개월 수(다른 때 있었으면 0, 날짜를 몰라 알 수 없으면 null). "
                    + "실패: 400 COMMON400, 404 SEARCH4042(없는 사람), 502 SEARCH5021")
    @PostMapping("/people/compare")
    public ApiResponse<Map<String, Object>> comparePeople(@Valid @RequestBody ComparePeopleRequest request,
                                                          Authentication authentication) {
        return ApiResponse.onSuccess(searchGraphService.comparePeople(authentication.getName(), request));
    }
}
