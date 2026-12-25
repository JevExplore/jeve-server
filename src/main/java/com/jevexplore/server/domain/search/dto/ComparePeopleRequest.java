package com.jevexplore.server.domain.search.dto;

import com.jevexplore.server.domain.search.support.SearchIds;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.UniqueElements;

import java.util.List;

/** 여러 인물 비교 (#187) */
public record ComparePeopleRequest(
        @Schema(description = "비교할 인물 ID 2~5명. 같은 사람을 두 번 넣을 수 없음")
        @NotNull @Size(min = 2, max = 5) @UniqueElements
        List<@NotNull @Pattern(regexp = SearchIds.PATTERN) String> people
) {
}
