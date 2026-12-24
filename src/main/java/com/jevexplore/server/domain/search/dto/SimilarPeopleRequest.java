package com.jevexplore.server.domain.search.dto;

import com.jevexplore.server.domain.search.support.SearchIds;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 비슷한 인재 (#182) */
public record SimilarPeopleRequest(
        @Schema(description = "지금 화면의 결과 인물 ID. 이 중 비슷한 사람을 먼저 보여 줌. 최대 500명, 안 보내면 빈 배열", nullable = true)
        @Size(max = 500) List<@NotNull @Pattern(regexp = SearchIds.PATTERN) String> resultPeople
) {

    public List<String> resultPeopleOrEmpty() {
        return resultPeople == null ? List.of() : resultPeople;
    }
}
