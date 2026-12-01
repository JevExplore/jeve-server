package com.jevexplore.server.domain.dictionary.controller;

import com.jevexplore.server.domain.dictionary.dto.DictionaryListResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryType;
import com.jevexplore.server.domain.dictionary.service.DictionaryQueryService;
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

@Tag(name = "별칭 사전", description = "고객사·기술·역할 별칭 사전 (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/dictionary")
@RequiredArgsConstructor
public class DictionaryQueryController {

    private final DictionaryQueryService dictionaryQueryService;

    @Operation(summary = "별칭 사전 목록",
            description = "마스터 코드별로 활성 별칭을 묶어 줌 (규칙마다 최신 revision이 active인 것만, 활성 별칭이 있는 코드만). "
                    + "종류(type)·검색어(query)로 거르고 페이지로 나눔. 정렬은 종류 순서(client, tech, role) → 코드 순. "
                    + "counts는 검색어에 맞는 종류별 개수(탭 숫자)로 type과 상관없이 전 종류. "
                    + "검색은 코드·이름·별칭에 대소문자 없이 포함. 별칭은 원래 표기, 원래 표기가 없으면 정규화한 조회 키(소문자)로 옴. "
                    + "type이 틀리거나 page·size가 범위를 벗어나면 400 COMMON400")
    @GetMapping
    public ApiResponse<DictionaryListResponse> list(
            @Parameter(description = "종류. 없으면 전체", schema = @Schema(allowableValues = {"client", "tech", "role"}))
            @RequestParam(required = false) String type,
            @Parameter(description = "검색어 (100자까지)", example = "spring")
            @RequestParam(required = false) @Size(max = 100) String query,
            @Parameter(description = "0부터", example = "0")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @Parameter(description = "1~200", example = "50")
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        // PostgreSQL text는 NUL(U+0000)을 못 받아서 500이 되니 400으로
        if (query != null && query.indexOf('\0') >= 0) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        DictionaryType dictionaryType = type == null || type.isBlank() ? null
                : DictionaryType.from(type).orElseThrow(() -> new ApiException(ErrorStatus.BAD_REQUEST));
        return ApiResponse.onSuccess(dictionaryQueryService.list(dictionaryType, query, page, size));
    }
}
