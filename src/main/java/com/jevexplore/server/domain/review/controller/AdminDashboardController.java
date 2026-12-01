package com.jevexplore.server.domain.review.controller;

import com.jevexplore.server.domain.review.service.ReviewService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** /api/v1/admin/** 이라 ADMIN(User2)만. 정규화 서버(jeve-jev) 관리자 홈 요약·처리 내역 API를 중계(#125) */
@Tag(name = "관리자 대시보드", description = "User2 관리자 홈 요약 및 처리 내역")
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminDashboardController {

    private final ReviewService reviewService;

    @Operation(summary = "관리자 홈 요약",
            description = "정규화 진행 현황(rows), 갈래별 대기(pendingByBranch: {clientProject, tech, role}), "
                    + "확신도 구간(confidenceBands), 최장 대기 일수(oldestWaitingDays), 최근 7일 승인 수(dailyApprovals, KST), "
                    + "반복 표기 상위 top개(repeatedNotations, branch 값은 client_project/tech/role 유지)를 반환. "
                    + "실패: 400 COMMON400, 502 REVIEW5021")
    @GetMapping("/dashboard/summary")
    public ApiResponse<Map<String, Object>> dashboardSummary(
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int top) {
        return ApiResponse.onSuccess(reviewService.dashboardSummary(top));
    }

    @Operation(summary = "처리 내역 목록",
            description = "User2 결정(review), 자동 확정(auto), 사전 등록·막음(dictionary)을 최신 순으로 반환(branch 값은 client_project/tech/role). "
                    + "각 항목에 personName(identity.person)과 actorName(auth.app_user, UUID인 경우)을 붙여 줌(없으면 null). "
                    + "다음 페이지는 응답 nextBefore 값을 before로 전달. 실패: 400 COMMON400, 502 REVIEW5021")
    @GetMapping("/changes")
    public ApiResponse<Map<String, Object>> listChanges(
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @RequestParam(defaultValue = "") @Size(max = 100) String before) {
        return ApiResponse.onSuccess(reviewService.listChanges(limit, before));
    }
}
