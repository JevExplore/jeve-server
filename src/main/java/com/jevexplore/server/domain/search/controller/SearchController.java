package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.search.dto.SearchAnswerRequest;
import com.jevexplore.server.domain.search.dto.SearchQuestionRequest;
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
            description = "status가 ready면 검색 결과(shape, total, rows), end면 guide 문구, ask면 되묻기 질문. "
                    + "ready, ask면 질문 기록이 남고 응답에 historyId가 옴 (새 검색이면 새 기록, 요청에 historyId를 주면 그 기록에 이어 붙임). "
                    + "최대 60초쯤 걸릴 수 있음. "
                    + "실패: 400 SEARCH4001(이어서 검색할 수 없음, previousSessionId를 null로 다시 보냄), "
                    + "404 SEARCH4043(historyId가 없거나 남의 기록), "
                    + "502 SEARCH5021(외부 호출 실패, 같은 요청 재시도)")
    @PostMapping("/questions")
    public ApiResponse<SearchResponse> sendQuestion(@Valid @RequestBody SearchQuestionRequest request,
                                                    Authentication authentication) {
        // JwtUserAuthenticationConverter가 name에 userId를 넣어 둠
        return ApiResponse.onSuccess(searchService.sendQuestion(authentication.getName(), request));
    }

    @Operation(summary = "되묻기 답 보내기",
            description = "ask로 받은 질문의 답(보기 번호, 0부터)을 보냄. 응답 모양은 질문 보내기와 같음. "
                    + "ask 응답의 historyId를 같이 보내면 결과가 나왔을 때 그 기록의 결과 인원이 바뀜. "
                    + "실패: 400 SEARCH4002(답 번호 오류), 404 SEARCH4041(없거나 끝난 sessionId, 처음부터 다시), "
                    + "404 SEARCH4043(historyId가 없거나 남의 기록), "
                    + "502 SEARCH5021(외부 호출 실패, 같은 요청 재시도)")
    @PostMapping("/answers")
    public ApiResponse<SearchResponse> sendAnswers(@Valid @RequestBody SearchAnswerRequest request,
                                                   Authentication authentication) {
        return ApiResponse.onSuccess(searchService.sendAnswers(authentication.getName(), request));
    }
}
