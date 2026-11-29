package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "마스터 목록 한 페이지")
public record MasterListResponse(
        @Schema(description = "이 페이지 항목 (종류 순서 → 코드 순)")
        List<MasterEntryResponse> entries,
        @Schema(description = "검색어에 맞는 전체 개수 (type 조건 포함)", example = "151")
        long total,
        @Schema(description = "검색어에 맞는 종류별 개수 (탭 숫자). type 조건과 상관없이 전 종류",
                example = "{\"client\": 12, \"project\": 40, \"tech\": 151, \"role\": 24, \"domain\": 8, \"program\": 6}")
        Map<String, Long> counts,
        @Schema(description = "0부터", example = "0")
        int page,
        @Schema(description = "페이지 크기", example = "50")
        int size
) {
}
