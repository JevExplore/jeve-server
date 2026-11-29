package com.jevexplore.server.domain.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import com.jevexplore.server.domain.search.support.SearchIds;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 결과 그래프에서 다시 묻기. resultPeople은 지금 화면 결과 인물(필터로 숨긴 사람 빼고), excluded는 숨긴 사람.
 * excluded는 안 보내면 빈 배열
 */
public record GraphQueryRequest(
        @Schema(description = "지금 결과의 검색 sessionId")
        @NotBlank @Size(max = 100) String sessionId,
        @Schema(description = "그래프 관계 질문 (500자). 질문에 따라 에이전트가 지금 결과 인물 안에서(scope=result) 또는 그래프 전체에서(scope=all) 찾음",
                example = "이 중 React를 써 본 사람")
        @NotBlank @Size(max = 500) String question,
        @Schema(description = "지금 화면의 결과 인물 ID (필터로 숨긴 사람 빼고, 500명까지)")
        @NotNull @Size(max = 500) List<@NotNull @Pattern(regexp = SearchIds.PATTERN) String> resultPeople,
        @Schema(description = "필터로 숨긴 인물 ID. scope=all(그래프 전체)에서도 답에서 뺌. resultPeople에서 빼는 것만으로는 scope=all 답에 다시 나올 수 있어서 같이 보내야 함. 최대 500명, 안 보내면 빈 배열", nullable = true)
        @Size(max = 500) List<@NotNull @Pattern(regexp = SearchIds.PATTERN) String> excluded
) {

    public List<String> excludedOrEmpty() {
        return excluded == null ? List.of() : excluded;
    }
}
