package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "고객사 필터 목록")
public record ClientOptionListResponse(
        @Schema(description = "이름 순. 마스터가 비어 있으면 []")
        List<ClientOptionResponse> clients
) {
}
