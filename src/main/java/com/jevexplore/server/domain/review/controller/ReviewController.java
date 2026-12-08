package com.jevexplore.server.domain.review.controller;

import com.jevexplore.server.domain.review.dto.ReviewDecisionRequest;
import com.jevexplore.server.domain.review.dto.ReviewListResponse;
import com.jevexplore.server.domain.review.dto.ReviewOpenRequest;
import com.jevexplore.server.domain.review.service.ReviewService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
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

import java.util.List;
import java.util.Map;

/** /api/v1/admin/** 이라 ADMIN(User2)만. 정규화 서버 검토 API를 내부로 부름 */
@Tag(name = "검토", description = "User2 검토 카드 목록, 열기, 결정")
@RestController
@RequestMapping("/api/v1/admin/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @Operation(summary = "검토 카드 목록",
            description = "result.totalCount는 status·personId 조건 기준 전체 건수(limit·offset 무관, 정규화 서버 헤더가 없으면 null). "
                    + "카드마다 personName(identity.person, 없으면 null), lastDecision이 있으면 actorName(auth.app_user, 없으면 null). "
                    + "status: open(기본), resolved, changes_requested, superseded. limit 1~200(기본 50). "
                    + "branch(client_project·tech·role), confidence(high 0.7 이상·medium 0.5~0.7·low 그 밖)는 여러 번 주면 OR, "
                    + "totalCount도 이 조건 기준. "
                    + "실패: 400 COMMON400, 502 REVIEW5021")
    @GetMapping
    public ApiResponse<ReviewListResponse> list(
            @RequestParam(defaultValue = "") @Size(max = 20) String personId,
            @RequestParam(defaultValue = "open") @Pattern(regexp = "^(open|resolved|changes_requested|superseded)$")
            String status,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset,
            @RequestParam(required = false) @Size(max = 3)
            List<@Pattern(regexp = "^(client_project|tech|role)$") String> branch,
            @RequestParam(required = false) @Size(max = 3)
            List<@Pattern(regexp = "^(high|medium|low)$") String> confidence) {
        return ApiResponse.onSuccess(reviewService.list(personId, status, limit, offset, branch, confidence));
    }

    @Operation(summary = "검토 카드 열기",
            description = "정규화가 끝난 이력의 갈래에 카드를 엶. 이미 있으면 그 카드. "
                    + "result.taskId는 결정 URL에 쓰는 카드 ID, result.decisionRevision은 결정 때 보낼 값. "
                    + "result.personName과 result.lastDecision.actorName(lastDecision이 있을 때)을 붙여 줌. "
                    + "result.card 안쪽 모양은 branch마다 다름. "
                    + "실패: 404 REVIEW4041(원천 이력 없음), 409 REVIEW4091(원천이 바뀜, 정규화 전), 502 REVIEW5021")
    @PostMapping
    public ApiResponse<Map<String, Object>> open(@Valid @RequestBody ReviewOpenRequest request) {
        return ApiResponse.onSuccess(reviewService.open(request));
    }

    @Operation(summary = "검토 결정",
            description = "approve 또는 changes_requested(note 필요). 결정한 사람은 로그인한 계정으로 기록. "
                    + "실패: 400 COMMON400, 400 REVIEW4001(결정 내용 오류), 404 REVIEW4041, "
                    + "409 REVIEW4091(카드가 바뀜, 다시 열어서 결정), 409 REVIEW4092(별칭 등록 충돌, 사전 추가 없이 승인 가능), 502 REVIEW5021. "
                    + "result는 결정 뒤 카드 (taskId, decisionRevision 포함). 결정 응답의 personName·lastDecision.actorName은 늘 null이라 "
                    + "화면 카드를 이걸로 통째로 바꾸면 이름이 사라짐 → 이름은 열기 응답 것을 그대로 쓰거나 목록을 다시 조회")
    @PostMapping("/{taskId}/decision")
    public ApiResponse<Map<String, Object>> decide(@PathVariable @Positive long taskId,
                                                   @Valid @RequestBody ReviewDecisionRequest request,
                                                   Authentication authentication) {
        // JwtUserAuthenticationConverter가 name에 userId를 넣어 둠
        return ApiResponse.onSuccess(reviewService.decide(authentication.getName(), taskId, request));
    }
}
