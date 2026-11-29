package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "고객사 필터에서 고를 수 있는 고객사 한 곳")
public record ClientOptionResponse(
        @Schema(description = "고객사 master 코드", example = "C0002")
        String clientId,
        @Schema(description = "화면에 보일 이름 (master.client.display_name)", example = "SK하이닉스")
        String name
) {
}
