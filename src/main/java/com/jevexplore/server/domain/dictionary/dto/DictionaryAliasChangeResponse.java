package com.jevexplore.server.domain.dictionary.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** 별칭 추가·비활성화 응답 (#127) */
public record DictionaryAliasChangeResponse(
        @Schema(description = "변경된 규칙 ID") UUID ruleId,
        @Schema(description = "적재된 규칙 리비전") long revision,
        @Schema(description = "사전 종류") DictionaryType type,
        @Schema(description = "대상 마스터 코드") String code,
        @Schema(description = "별칭 원래 표기") String alias,
        @Schema(description = "정규화한 조회 키 (소문자·공백 정리)") String aliasKey,
        @Schema(description = "규칙 상태 (active | inactive)") String status,
        @Schema(description = "갱신된 dictionary.catalog.revision") long catalogRevision,
        @Schema(description = "사전 버전") String dictionaryVersion,
        @Schema(description = "생성된 재판정 작업 ID (ops.refresh_job)") UUID refreshJobId,
        @Schema(description = "영향받은 규칙 수 (추가는 1, 비활성화는 끈 규칙 수)") int affectedCount
) {
}
