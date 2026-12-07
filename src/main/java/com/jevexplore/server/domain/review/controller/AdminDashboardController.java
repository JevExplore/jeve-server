package com.jevexplore.server.domain.review.controller;

import com.jevexplore.server.domain.review.dto.ChangeFilter;
import com.jevexplore.server.domain.review.service.ReviewService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;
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
            description = "User2 결정(review), 자동 확정(auto), 사전 등록·막음(dictionary), 마스터 추가(master)를 최신 순으로 반환(branch 값은 client_project/tech/role). "
                    + "각 항목에 personName(identity.person)과 actorName(auth.app_user, UUID인 경우)을 붙여 줌(없으면 null). "
                    + "조건은 정규화 서버가 먼저 걸고 그 결과 기준으로 nextBefore를 줌. 다음 페이지는 같은 조건에 nextBefore를 before로 전달. "
                    + "source(review·auto·dictionary·master), action(approve, changes_requested, auto_confirm, alias_add, alias_deactivate, alias_block, master_create), "
                    + "actor(처리자 userId 또는 jev 같은 값)는 여러 번 주면 OR. since는 이 시각 이후(ISO-8601, 예: 2026-12-03T00:00:00+09:00). "
                    + "q는 표기·결과 코드·이름·처리자(표시 이름, 로그인 아이디 포함)·사람 ID 검색. "
                    + "counts({all, review, auto, dictionary, master})는 source만 빼고 나머지 조건을 건 출처별 건수(탭 옆 숫자). "
                    + "master(master.change_log의 추가 기록)는 정규화 서버가 같이 읽어 줘야 나옴. 사업 묶음(B 코드)은 jeve-jev#87 배포부터 포함. 정규화 서버가 아직 master를 모르면 source=master는 400 REVIEW4001이고 counts에 master가 없음. "
                    + "실패: 400 COMMON400, 502 REVIEW5021")
    @GetMapping("/changes")
    public ApiResponse<Map<String, Object>> listChanges(
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @RequestParam(defaultValue = "") @Size(max = 100) String before,
            @RequestParam(required = false) @Size(max = 4)
            List<@Pattern(regexp = "^(review|auto|dictionary|master)$") String> source,
            @RequestParam(required = false) @Size(max = 10) List<@Size(max = 40) String> action,
            @RequestParam(required = false) @Size(max = 20) List<@Size(max = 100) String> actor,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime since,
            @RequestParam(defaultValue = "") @Size(max = 100) String q) {
        return ApiResponse.onSuccess(reviewService.listChanges(limit, before,
                new ChangeFilter(source, action, actor, since, q, null)));
    }
}
