package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.search.client.SearchAgentClient.ReplayPeriod;
import com.jevexplore.server.domain.search.dto.QuestionHistoryListResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryResponse;
import com.jevexplore.server.domain.search.dto.QuestionHistoryUpdateRequest;
import com.jevexplore.server.domain.search.dto.SearchResponse;
import com.jevexplore.server.domain.search.service.QuestionHistoryService;
import com.jevexplore.server.domain.search.service.SearchService;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@Tag(name = "질문 기록", description = "내가 물어본 질문 (사이드바, 홈 최근 검색). 질문 보내기가 성공하면 자동으로 남음")
@RestController
@RequestMapping("/api/v1/search/histories")
@RequiredArgsConstructor
public class QuestionHistoryController {

    private final QuestionHistoryService questionHistoryService;
    private final SearchService searchService;

    @Operation(summary = "내 질문 기록",
            description = "최근에 묻거나 이어 물은 순서(updatedAt 내림차순), 최대 100건. 고정은 pinned로 화면에서 따로 묶음. "
                    + "지운 기록은 안 나옴")
    @GetMapping
    public ApiResponse<QuestionHistoryListResponse> list(Authentication authentication) {
        return ApiResponse.onSuccess(questionHistoryService.list(userId(authentication)));
    }

    @Operation(summary = "결과 다시 열기",
            description = "사이드바에서 기록을 눌렀을 때. 저장된 쿼리로 결과를 다시 만들어서 질문 보내기의 ready와 같은 모양으로 줌. "
                    + "step(1부터)을 생략하면 마지막 단계를 열고, 범위를 벗어나면 400. 어느 단계에서든 이어 물을 수 있고, 마지막 단계가 아니면 그 단계에서 갈라져 저장됨. "
                    + "questions는 처음 질문부터 갈래를 따라 이 단계까지 이어 물은 순서이고 마지막이 지금 결과의 질문 "
                    + "(예: [\"KEPLA 같이 한 사람\", \"이 중 Java 쓴 사람\"]). steps는 전체 단계의 질문·앞 단계·인원·시각·재현 가능 여부, selectedStep은 연 단계, canFollowUp은 늘 true. "
                    + "결과는 지금 그래프 기준이라 처음 봤을 때와 다를 수 있음. "
                    + "409 SEARCH4091: 저장된 쿼리가 없거나(쿼리 없는 ready였던 기록), "
                    + "에이전트가 지금 그래프로 다시 만들 수 없다고 할 때(기록 손상, 저장 쿼리 검사 실패, 결과 모양 불일치). 오류 result의 selectedStep과 steps로 다른 단계를 고를 수 있음. "
                    + "다시 시도해도 같으니 자동으로 다시 검색하지 말고 '다시 열 수 없음'을 보여 주고, 사용자가 새 검색을 고를 때만 "
                    + "question을 previousSessionId: null로 보냄 (자동으로 보내면 열 때마다 새 기록이 쌓이고 이어 물은 조건도 빠짐). "
                    + "없거나 남의 기록이면 404 SEARCH4043, 에이전트 실패는 502 SEARCH5021, "
                    + "이어 물을 연결을 못 남기면(Redis 장애) 503 SEARCH5031 → 잠시 뒤 다시 열기. "
                    + "from, to(YYYY-MM-DD)를 주면 그 기간 결과만 다시 만들어 rows, total, people, evidence를 채우고 periods는 빠짐. "
                    + "둘 다 주거나 둘 다 빼야 하고 from이 to보다 늦으면 400 COMMON400. 질문 기록에 단계는 안 쌓이고 새 sessionId로 이어 물음. "
                    + "기간 필터를 쓸 수 없는 결과(참여 조건 없음, 질문에 기간 있음, 기간을 넣을 수 없는 Text2Cypher 기록)면 409 SEARCH4092")
    @GetMapping("/{historyId}/result")
    public ApiResponse<SearchResponse> reopen(@PathVariable UUID historyId,
                                              @RequestParam(required = false) @Min(1) Integer step,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                              Authentication authentication) {
        if ((from == null) != (to == null) || (from != null && from.isAfter(to))) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        ReplayPeriod period = from == null ? null : ReplayPeriod.of(from, to);
        return ApiResponse.onSuccess(searchService.reopen(authentication.getName(), historyId, step, period));
    }

    @Operation(summary = "이름 변경·고정",
            description = "바꿀 칸만 보냄. 예: {\"pinned\": true}, {\"title\": \"SOFA AWS\"}. title \"\"이면 처음 질문으로 되돌림. "
                    + "이름·고정만 바꾸면 목록 순서는 안 바뀜. 둘 다 없거나 60자 넘으면 400 COMMON400, "
                    + "없거나 남의 기록이면 404 SEARCH4043")
    @PatchMapping("/{historyId}")
    public ApiResponse<QuestionHistoryResponse> update(@PathVariable UUID historyId,
                                                       @Valid @RequestBody QuestionHistoryUpdateRequest request,
                                                       Authentication authentication) {
        return ApiResponse.onSuccess(questionHistoryService.update(userId(authentication), historyId, request));
    }

    @Operation(summary = "지우기", description = "목록에서 숨김. result는 null. 없거나 남의 기록이면 404 SEARCH4043")
    @DeleteMapping("/{historyId}")
    public ApiResponse<Void> delete(@PathVariable UUID historyId, Authentication authentication) {
        questionHistoryService.delete(userId(authentication), historyId);
        return ApiResponse.onSuccess(null);
    }

    private UUID userId(Authentication authentication) {
        return UUID.fromString(authentication.getName());
    }
}
