package com.jevexplore.server.domain.search.dto;

import java.util.List;

/** 내 질문 기록 (최근 순) */
public record QuestionHistoryListResponse(List<QuestionHistoryResponse> histories) {
}
