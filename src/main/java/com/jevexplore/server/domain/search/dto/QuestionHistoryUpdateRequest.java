package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 바꿀 칸만 보냄. 둘 다 없으면 400.
 * title: 앞뒤 공백을 빼고 1~60자. 빈 문자열("")이면 이름을 지워서 처음 질문으로 돌아감
 */
@Schema(description = "질문 기록 이름 변경·고정. 바꿀 칸만 보냄")
public record QuestionHistoryUpdateRequest(
        @Schema(description = "새 이름 (앞뒤 공백을 빼고 60자까지). \"\"이나 공백만이면 처음 질문으로 되돌림", example = "SOFA AWS 경험자")
        @Size(max = 60) @Pattern(regexp = "[^\\x00]*") String title,
        @Schema(description = "고정 여부", example = "true")
        Boolean pinned
) {

    /** @Size보다 먼저 공백을 빼서, 빼고 60자면 통과. 공백만 있는 이름은 ""(지우기)로 */
    public QuestionHistoryUpdateRequest {
        title = title == null ? null : title.strip();
    }

    @AssertTrue(message = "title이나 pinned 중 하나는 보내야 합니다.")
    @Schema(hidden = true)
    public boolean isAnyFieldPresent() {
        return title != null || pinned != null;
    }
}
