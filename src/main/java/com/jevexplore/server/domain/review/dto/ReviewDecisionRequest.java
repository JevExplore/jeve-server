package com.jevexplore.server.domain.review.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 검토 결정. 결정한 사람(actor)은 받지 않고 로그인한 ADMIN의 userId를 넣음.
 * decisionRevision은 카드를 받았을 때의 값. 그사이 바뀌었으면 409 REVIEW4091 (다시 열어서 결정)
 */
public record ReviewDecisionRequest(
        @Schema(description = "approve(승인) 또는 changes_requested(수정 요청)", example = "approve")
        @NotNull @Pattern(regexp = "^(approve|changes_requested)$") String action,
        @Schema(description = "카드를 받았을 때의 decisionRevision. 그사이 바뀌었으면 409 REVIEW4091", example = "3")
        @NotNull @Positive Long decisionRevision,
        @Schema(description = "검토 메모 (2000자). changes_requested면 필수", example = "고객사 표기 확인 부탁드려요", nullable = true)
        @Size(max = 2000) String note,
        @Schema(description = "이번 결정 대상으로 고른 카드 항목의 ID. 카드에 보이는 검토 항목 ID 문자열을 그대로 (taskId, 후보의 projectId 같은 master 코드 아님. 100개, 각 64자까지). "
                + "안 보내거나 null이면 정규화 서버에 안 넘기고, []는 그대로 넘김", nullable = true)
        @Size(max = 100) List<@NotNull @NotBlank @Size(max = 64) String> itemIds,
        // master 코드 (P0505, C0002). 빈 값, 공백은 400
        @Schema(description = "고른 프로젝트 master 코드. 빈 값은 400", example = "P0505", nullable = true)
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,20}$") String projectId,
        @Schema(description = "고른 고객사 master 코드. 빈 값은 400", example = "C0002", nullable = true)
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,20}$") String clientId,
        @Schema(description = "입사 전 경력이면 true", nullable = true)
        Boolean preHire,
        @Schema(description = "승인하면서 표기를 별칭 사전에 넣을지. 안 보내면 false", nullable = true)
        Boolean registerAlias,
        @Schema(description = "사전에 넣을 표기 (승인 + registerAlias=true일 때)", nullable = true)
        @Size(max = 50) List<@NotNull @Valid Alias> aliases
) {

    /** 안 보내면 false (Jackson 3는 빠진 primitive를 오류로 봐서 Boolean으로 받음) */
    public boolean registerAliasOrFalse() {
        return Boolean.TRUE.equals(registerAlias);
    }

    /** 승인 + 사전 추가: 이 표기를 사전에 넣음 */
    public record Alias(
            @Schema(description = "사전에 넣을 표기 (200자)", example = "하이닉스") @NotBlank @Size(max = 200) String text,
            @Schema(description = "그 표기가 나온 카드 항목 ID") @NotBlank @Size(max = 64) String itemId) {
    }
}
