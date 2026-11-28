package com.jevexplore.server.domain.review.dto;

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
        @NotNull @Pattern(regexp = "^(approve|changes_requested)$") String action,
        @NotNull @Positive Long decisionRevision,
        @Size(max = 2000) String note,
        @Size(max = 100) List<@NotNull @NotBlank @Size(max = 64) String> itemIds,
        // master 코드 (P0505, C0002). 빈 값, 공백은 400
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,20}$") String projectId,
        @Pattern(regexp = "^[A-Za-z0-9_-]{1,20}$") String clientId,
        Boolean preHire,
        Boolean registerAlias,
        @Size(max = 50) List<@NotNull @Valid Alias> aliases
) {

    /** 안 보내면 false (Jackson 3는 빠진 primitive를 오류로 봐서 Boolean으로 받음) */
    public boolean registerAliasOrFalse() {
        return Boolean.TRUE.equals(registerAlias);
    }

    /** 승인 + 사전 추가: 이 표기를 사전에 넣음 */
    public record Alias(@NotBlank @Size(max = 200) String text, @NotBlank @Size(max = 64) String itemId) {
    }
}
