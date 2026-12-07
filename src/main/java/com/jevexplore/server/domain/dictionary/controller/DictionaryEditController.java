package com.jevexplore.server.domain.dictionary.controller;

import com.jevexplore.server.domain.dictionary.dto.DictionaryAliasChangeResponse;
import com.jevexplore.server.domain.dictionary.dto.DictionaryAliasRequest;
import com.jevexplore.server.domain.dictionary.service.DictionaryEditService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** /api/v1/admin/** 이라 ADMIN(User2)만 접근 가능. 별칭 사전 추가·비활성화 (#127) */
@Tag(name = "별칭 사전", description = "고객사·기술·역할 별칭 사전 (ADMIN)")
@RestController
@RequestMapping("/api/v1/admin/dictionary/aliases")
@RequiredArgsConstructor
public class DictionaryEditController {

    private final DictionaryEditService dictionaryEditService;

    @Operation(summary = "별칭 추가",
            description = "마스터 코드에 새 별칭을 추가함. 원래 표기는 alias_text에, 정규화한 키(NFC·유니코드 공백 정리·소문자)는 alias_key에 저장. "
                    + "같은 키의 기존 규칙이 inactive면 revision + 1로 재활성화. "
                    + "다른 코드에 이미 active인 별칭을 옮기려면 먼저 비활성화(/deactivate) 후 다시 추가해야 함. "
                    + "저장 시 dictionary.catalog.revision을 +1 하고 ops.refresh_job(RULE_CHANGE, pending)을 생성함 "
                    + "(신규 행은 즉시 최신 규칙이 반영되며, 기존 판정 행 재판정은 jeve-jev가 refresh_job을 처리하기 시작한 뒤 적용). "
                    + "실패: 400 COMMON400, 404 DICTIONARY4041(마스터 코드 없음), "
                    + "409 DICTIONARY4091(금지/막힌 표기, 다른 코드의 활성 별칭 또는 마스터 이름과 겹침), 409 DICTIONARY4092(같은 코드에 이미 등록됨)")
    @PostMapping
    public ResponseEntity<ApiResponse<DictionaryAliasChangeResponse>> addAlias(
            @Valid @RequestBody DictionaryAliasRequest request,
            Authentication authentication) {
        DictionaryAliasChangeResponse result = dictionaryEditService.addAlias(authentication.getName(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.onSuccess(result));
    }

    @Operation(summary = "별칭 비활성화(끄기)",
            description = "별칭을 물리 삭제하지 않고 최신 active 규칙에 revision + 1, status='inactive' 행을 쌓아 끔. "
                    + "비활성화 시 dictionary.catalog.revision을 +1 하고 ops.refresh_job(RULE_CHANGE, pending)을 생성함 "
                    + "(기존 판정 행 재판정은 jeve-jev가 refresh_job을 처리하기 시작한 뒤 적용). "
                    + "실패: 400 COMMON400, 404 DICTIONARY4042(활성 별칭 없음)")
    @PatchMapping("/deactivate")
    public ApiResponse<DictionaryAliasChangeResponse> deactivateAlias(
            @Valid @RequestBody DictionaryAliasRequest request,
            Authentication authentication) {
        return ApiResponse.onSuccess(dictionaryEditService.deactivateAlias(authentication.getName(), request));
    }
}
