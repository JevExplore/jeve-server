package com.jevexplore.server.domain.search.dto;

import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.QuestionHistoryRow;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/** 질문 기록 한 건 (client questionRecordSchema 칸에 맞춤. ID만 규칙대로 historyId라 프론트에서 id로 바꿔 씀) */
@Schema(description = "질문 기록 한 건")
public record QuestionHistoryResponse(
        @Schema(description = "기록 ID. 검색 응답의 historyId와 같은 값. 결과 화면 주소(/search/{historyId}), 이름 변경·고정·지우기에 씀. 이어 묻기는 이 ID가 아니라 마지막 ready의 sessionId를 previousSessionId로 보냄",
                example = "6b0f1c2e-3a4d-4c5b-8e9f-0a1b2c3d4e5f")
        UUID historyId,
        @Schema(description = "사이드바에 보이는 이름. 이름을 안 바꿨으면 처음 질문", example = "SOFA 사업 AWS 경험자")
        String title,
        @Schema(description = "처음 물어본 질문 그대로", example = "SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람")
        String question,
        @Schema(description = "고정 여부 (사이드바 '고정됨' 묶음)", example = "false")
        boolean pinned,
        @Schema(description = "마지막으로 받은 결과 인원. 아직 결과가 없으면 null", example = "3", nullable = true)
        Integer resultCount,
        @Schema(description = "처음 물어본 때 (ISO 8601)", example = "2026-11-28T10:20:00Z")
        Instant askedAt,
        @Schema(description = "마지막으로 이어 묻거나 결과가 바뀐 때. 목록은 이 순서", example = "2026-11-28T10:25:00Z")
        Instant updatedAt
) {

    public static QuestionHistoryResponse from(QuestionHistoryRow row) {
        return new QuestionHistoryResponse(row.historyId(),
                row.title() == null ? row.question() : row.title(),
                row.question(), row.pinned(), row.resultCount(), row.createdAt(), row.updatedAt());
    }
}
