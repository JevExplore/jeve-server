package com.jevexplore.server.domain.review.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/** 카드 모양(card)은 갈래마다 달라서 정규화 서버 응답을 키만 camelCase로 바꿔서 넘김 */
public record ReviewListResponse(
        @Schema(description = "현재 페이지의 검토 카드 목록")
        List<Map<String, Object>> reviews,
        @Schema(description = "status·personId·branch·confidence 조건 기준 전체 카드 건수 (limit·offset 무관, 정규화 서버 헤더가 없으면 null)", nullable = true, example = "12")
        Long totalCount) {
}
