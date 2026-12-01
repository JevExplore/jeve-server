package com.jevexplore.server.domain.dictionary.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** 사전 한 줄 (client DictionaryEntry와 같은 칸). 코드·이름·분류는 마스터, 별칭만 사전 */
@Schema(description = "사전 한 줄: 마스터 코드 하나와 그 코드로 가는 활성 별칭")
public record DictionaryEntryResponse(
        @Schema(description = "종류", example = "tech")
        DictionaryType type,
        @Schema(description = "마스터 코드", example = "S0151")
        String code,
        @Schema(description = "이름 (고객사는 화면 표시 이름)", example = "Spring Boot")
        String name,
        @Schema(description = "분류. 고객사 = 도메인, 기술 = 분류, 역할 = 그룹. 없으면 빈 문자열", example = "Backend Framework")
        String category,
        @Schema(description = "활성 별칭, 글자 코드 순. 원래 표기(alias_text)를 주고, 원래 표기가 없는 규칙은 "
                + "정규화한 조회 키(alias_key: 앞뒤 공백 제거, 공백 하나로, 소문자)로 줌", example = "[\"SK Telecom\", \"SKT\"]")
        List<String> aliases
) {
}
