package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
import com.jevexplore.server.domain.search.dto.SearchRefineRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.service.SearchService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "검색", description = "자연어 질문으로 사람 찾기. 검색 에이전트를 내부로 호출함")
@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;

    @Operation(summary = "질문 보내기",
            description = "status가 ready면 검색 결과(shape, total, rows), end면 reason과 guide 문구. "
                    + "ready면 질문 기록이 남고 응답에 historyId가 옴 (기록 저장이 실패하면 없이 옴). 새 검색이면 새 기록, previousSessionId로 이어 물으면 서버가 그 세션의 기록에 붙임. "
                    + "최대 60초쯤 걸릴 수 있음. "
                    + "실패: 400 SEARCH4001(이어서 검색할 수 없음, previousSessionId를 null로 다시 보냄), "
                    + "502 SEARCH5021(외부 호출 실패, 같은 요청 재시도)")
    @PostMapping("/questions")
    public ApiResponse<SearchResponse> sendQuestion(@Valid @RequestBody SearchQuestionRequest request,
                                                    Authentication authentication) {
        // JwtUserAuthenticationConverter가 name에 userId를 넣어 둠
        return ApiResponse.onSuccess(searchService.sendQuestion(authentication.getName(), request));
    }

    @Operation(summary = "조건 빼고 다시 검색",
            description = "결과가 0명인 ready 응답의 conditions에서 하나를 골라 빼고 다시 검색함. LLM을 안 불러서 질문 보내기보다 빠름. "
                    + "응답은 질문 보내기의 ready와 같고 question(\"Kafka 조건 빼기\")이 더 옴. 질문 기록에는 그 말로 한 단계가 이어짐. "
                    + "실패: 400 COMMON400(그 검색에 없는 조건), 404 SEARCH4041(없거나 끝난 검색), 502 SEARCH5021")
    @PostMapping("/refine")
    public ApiResponse<SearchResponse> refine(@Valid @RequestBody SearchRefineRequest request,
                                              Authentication authentication) {
        return ApiResponse.onSuccess(searchService.refine(authentication.getName(), request));
    }
}
