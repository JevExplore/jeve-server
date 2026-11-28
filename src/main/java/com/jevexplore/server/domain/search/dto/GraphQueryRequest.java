package com.jevexplore.server.domain.search.dto;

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
        @NotBlank @Size(max = 100) String sessionId,
        @NotBlank @Size(max = 500) String question,
        @NotNull @Size(max = 500) List<@NotNull @Pattern(regexp = SearchIds.PATTERN) String> resultPeople,
        @Size(max = 500) List<@NotNull @Pattern(regexp = SearchIds.PATTERN) String> excluded
) {

    public List<String> excludedOrEmpty() {
        return excluded == null ? List.of() : excluded;
    }
}
