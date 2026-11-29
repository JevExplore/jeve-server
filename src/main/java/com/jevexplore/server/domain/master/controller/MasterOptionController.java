package com.jevexplore.server.domain.master.controller;

import com.jevexplore.server.domain.master.dto.ClientOptionListResponse;
import com.jevexplore.server.domain.master.service.MasterQueryService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 검색 화면(User1)이 고르는 마스터 목록. 관리용 전체 조회는 /api/v1/admin/masters (ADMIN) */
@Tag(name = "검색 필터 목록", description = "검색 결과 필터에서 고를 수 있는 값 (로그인한 사용자 누구나)")
@RestController
@RequestMapping("/api/v1/masters")
@RequiredArgsConstructor
public class MasterOptionController {

    private final MasterQueryService masterQueryService;

    @Operation(summary = "고객사 필터 목록",
            description = "검색 결과 고객사 필터 '+ 추가'에서 고를 고객사 전부. 이름(display_name) 순, 같은 이름이면 코드 순. "
                    + "필터 값은 이름이 같은 다른 고객사와 헷갈리지 않게 clientId로 들고 있는 걸 권장. 토큰 없으면 401 AUTH4003")
    @GetMapping("/clients")
    public ApiResponse<ClientOptionListResponse> clients() {
        return ApiResponse.onSuccess(masterQueryService.clientOptions());
    }
}
