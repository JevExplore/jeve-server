package com.jevexplore.server.domain.search.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/** 받은 버튼 하나로 다시 검색 (#180, #182). remove, add, order 중 하나만 */
public record SearchRefineRequest(
        @Schema(description = "버튼을 준 ready 응답의 sessionId", example = "s-1")
        @NotBlank @Size(max = 100) String sessionId,
        @Schema(description = "빼거나 넓힐 조건. 그 응답 conditions의 key", example = "0.tech", nullable = true)
        @Size(max = 32) String remove,
        @Schema(description = "더할 조건. 그 응답 suggestions의 key", example = "tech:S0036", nullable = true)
        @Size(max = 32) String add,
        @Schema(description = "바꿀 정렬 기준. 그 응답 orders의 key", example = "name", nullable = true)
        @Size(max = 32) String order
) {

    @AssertTrue(message = "remove, add, order 중 하나만 보내야 합니다.")
    @JsonIgnore
    @Schema(hidden = true)
    public boolean isOneChange() {
        List<String> sent = Stream.of(remove, add, order).filter(Objects::nonNull).toList();
        return sent.size() == 1 && StringUtils.hasText(sent.get(0));
    }
}
