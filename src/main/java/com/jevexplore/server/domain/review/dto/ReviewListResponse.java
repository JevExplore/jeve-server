package com.jevexplore.server.domain.review.dto;

import java.util.List;
import java.util.Map;

/** 카드 모양(card)은 갈래마다 달라서 정규화 서버 응답을 키만 camelCase로 바꿔서 넘김 */
public record ReviewListResponse(List<Map<String, Object>> reviews) {
}
