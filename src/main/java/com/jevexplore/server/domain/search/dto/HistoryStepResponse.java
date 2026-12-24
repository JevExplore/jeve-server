package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "질문 기록의 한 단계. parentStep은 이어 물은 앞 단계 번호 (처음 질문은 null). 이전 기록에서 수집되지 않은 결과 인원과 시각은 null.")
public record HistoryStepResponse(int step, Integer parentStep, String question, Integer resultCount, Instant askedAt,
                                  boolean replayable) {
}
