package com.jevexplore.server.domain.dictionary.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 별칭 추가·비활성화 요청 (#127) */
public record DictionaryAliasRequest(
        @Schema(description = "사전 종류", allowableValues = {"client", "tech", "role"}, example = "client")
        @NotBlank String type,
        @Schema(description = "대상 마스터 코드", example = "C0001")
        @NotBlank @Size(max = 10) String code,
        @Schema(description = "별칭 원래 표기 (200자 이하)", example = "SK Telecom")
        @NotBlank @Size(max = 200) String alias
) {
}
