package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 마스터 한 줄 (client MasterEntry와 같은 칸) */
@Schema(description = "마스터 한 줄")
public record MasterEntryResponse(
        @Schema(description = "종류", example = "tech")
        MasterType type,
        @Schema(description = "마스터 코드", example = "S0151")
        String code,
        @Schema(description = "이름 (고객사는 화면 표시 이름)", example = "Spring Boot")
        String name,
        @Schema(description = "분류. 고객사 = 도메인, 프로젝트 = 고객사 · 계약 기간, 사업 묶음 = 고객사 · 유형, 역할 = 그룹, "
                + "기술 = 분류, 도메인 = 빈 문자열", example = "Backend Framework")
        String category,
        @Schema(description = "활성 별칭 수. 고객사·기술·역할만, 나머지는 null", example = "3", nullable = true)
        Integer aliasCount
) {
}
