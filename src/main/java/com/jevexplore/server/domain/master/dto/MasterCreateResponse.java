package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** 마스터 추가 결과 (#150). type·code·name·category·aliasCount는 마스터 목록 한 줄과 같은 값 */
@Schema(description = "추가한 마스터")
public record MasterCreateResponse(
        @Schema(description = "종류", example = "project")
        MasterType type,
        @Schema(description = "서버가 매긴 마스터 코드", example = "P1065")
        String code,
        @Schema(description = "이름 (고객사는 화면 표시 이름)", example = "KB손해보험 보상 시스템 고도화")
        String name,
        @Schema(description = "분류. 마스터 목록 category와 같은 규칙", example = "KB손해보험 · 2026.01 – 2026.12")
        String category,
        @Schema(description = "활성 별칭 수. 고객사·기술·역할은 0, 나머지는 null", example = "0", nullable = true)
        Integer aliasCount,
        @Schema(description = "남긴 변경 기록 ID (master.change_log)")
        UUID changeId
) {
}
