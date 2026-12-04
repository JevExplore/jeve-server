package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 마스터 추가가 409 MASTER4091로 막혔을 때 result에 주는 이미 있는 마스터 (#150) */
@Schema(description = "겹친 마스터")
public record MasterConflictResponse(
        @Schema(description = "종류", example = "project")
        MasterType type,
        @Schema(description = "이미 있는 마스터 코드", example = "P0012")
        String code,
        @Schema(description = "그 마스터 이름 (고객사는 화면 표시 이름)", example = "KB손해보험 보상 시스템 고도화")
        String name,
        @Schema(description = "겹친 곳. name = 이름 칸(고객사 정식·표시 이름·약어, 역할 이름·전체 이름·한글 이름), alias = 별칭 사전",
                allowableValues = {"name", "alias"}, example = "name")
        String matchedBy
) {
}
