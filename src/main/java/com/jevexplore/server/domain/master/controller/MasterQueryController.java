package com.jevexplore.server.domain.master.controller;

import com.jevexplore.server.domain.master.dto.MasterListResponse;
import com.jevexplore.server.domain.master.dto.MasterType;
import com.jevexplore.server.domain.master.service.MasterQueryService;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "마스터 데이터", description = "고객사·프로젝트·기술·역할·도메인·사업 묶음 마스터 조회, 고객사·프로젝트·기술·사업 묶음 추가 (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/masters")
@RequiredArgsConstructor
public class MasterQueryController {

    private final MasterQueryService masterQueryService;

    @Operation(summary = "마스터 목록",
            description = "종류(type)·검색어(query)로 거르고 페이지로 나눠 줌. 정렬은 종류 순서(client, project, tech, role, domain, "
                    + "program) → 코드 순. counts는 검색어에 맞는 종류별 개수(탭 숫자)로 type과 상관없이 전 종류. "
                    + "검색은 코드·이름·표시 이름·약어·한글 이름 등에 대소문자 없이 포함. "
                    + "type이 틀리거나 page·size가 범위를 벗어나면 400 COMMON400")
    @GetMapping
    public ApiResponse<MasterListResponse> list(
            @Parameter(description = "종류. 없으면 전체", schema = @Schema(allowableValues = {
                    "client", "project", "tech", "role", "domain", "program"}))
            @RequestParam(required = false) String type,
            @Parameter(description = "검색어 (100자까지)", example = "java")
            @RequestParam(required = false) @Size(max = 100) String query,
            @Parameter(description = "0부터", example = "0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "1~200", example = "50")
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        // PostgreSQL text는 NUL(U+0000)을 못 받아서 500이 되니 400으로
        if (query != null && query.indexOf('\0') >= 0) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        MasterType masterType = type == null || type.isBlank() ? null
                : MasterType.from(type).orElseThrow(() -> new ApiException(ErrorStatus.BAD_REQUEST));
        return ApiResponse.onSuccess(masterQueryService.list(masterType, query, page, size));
    }
}
