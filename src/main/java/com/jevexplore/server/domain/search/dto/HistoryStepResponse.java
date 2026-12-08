package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "질문 기록의 한 단계. 이전 기록에서 수집되지 않은 결과 인원과 시각은 null.")
public record HistoryStepResponse(int step, String question, Integer resultCount, Instant askedAt, boolean replayable) {
}
