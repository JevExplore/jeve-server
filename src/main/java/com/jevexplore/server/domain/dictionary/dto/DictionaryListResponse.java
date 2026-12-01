package com.jevexplore.server.domain.dictionary.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

@Schema(description = "별칭 사전 한 페이지")
public record DictionaryListResponse(
        @Schema(description = "사전 버전 (dictionary.catalog). 사전을 아직 안 넣었으면 null", example = "0.4.0", nullable = true)
        String version,
        @Schema(description = "이 페이지 항목 (종류 순서 client, tech, role → 코드 순)")
        List<DictionaryEntryResponse> entries,
        @Schema(description = "검색어에 맞는 전체 개수 (type 조건 포함)", example = "151")
        long total,
        @Schema(description = "검색어에 맞는 종류별 개수 (탭 숫자). type 조건과 상관없이 전 종류",
                example = "{\"client\": 12, \"tech\": 151, \"role\": 24}")
        Map<String, Long> counts,
        @Schema(description = "0부터", example = "0")
        int page,
        @Schema(description = "페이지 크기", example = "50")
        int size
) {
}
