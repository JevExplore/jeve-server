package com.jevexplore.server.domain.master.controller;

import com.jevexplore.server.domain.master.dto.MasterCreateRequest;
import com.jevexplore.server.domain.master.dto.MasterCreateResponse;
import com.jevexplore.server.domain.master.service.MasterEditService;
import com.jevexplore.server.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** /api/v1/admin/** 이라 ADMIN(User2)만. 새 마스터 추가 (#150) */
@Tag(name = "마스터 데이터")
@RestController
@RequestMapping("/api/v1/admin/masters")
@RequiredArgsConstructor
public class MasterEditController {

    private final MasterEditService masterEditService;

    @Operation(summary = "마스터 추가",
            description = "client · project · tech · program 마스터를 새로 만들고 바로 반영함 (요청·승인 단계 없음). "
                    + "종류별 필수 칸: project = name·clientId·domainId·contractStart·contractEnd(programId 선택), "
                    + "client = name·displayName·domainId(abbr 선택), tech = name·category, program = name·clientId·programType"
                    + "(단계형·일반·연도별 운영·연도별 용역·대형 중 하나). role · domain은 만들 수 없어서 400 COMMON400. "
                    + "그 종류에 없는 칸은 무시. 글자는 앞뒤 공백을 빼고 저장. "
                    + "코드는 서버가 종류별 다음 번호로 매김(C·P·S·B + 4자리, 예: P1065. 9999를 넘으면 P10000처럼 자릿수가 늘어남). 날짜는 YYYY-MM-DD. "
                    + "같은 종류에 이름 칸(고객사 정식·표시 이름·약어 포함)이 대소문자·공백 무시하고 같거나, "
                    + "같은 표기가 별칭 사전에 활성 별칭으로 있으면 409 MASTER4091이고 result에 겹친 마스터 {type, code, name, matchedBy}를 줌. "
                    + "같은 트랜잭션에서 master.change_log(status applied, change create)를 남김. "
                    + "정규화 워커가 새 마스터를 읽는 건 jeve-jev 쪽 작업이라 반영 전까지는 같은 이름이 또 검토로 올 수 있음. "
                    + "성공은 201(result = MasterCreateResponse). "
                    + "실패: 400 COMMON400(type·필수 칸·길이·날짜·짝 없는 서로게이트), 404 MASTER4041(고객사·도메인·사업 묶음 코드 없음), 409 MASTER4091")
    // Springdoc은 ResponseEntity로 정한 201을 못 읽어 200으로 적으니 성공과 충돌 응답을 직접 선언 (이름 충돌은 swagger ApiResponse를 풀네임으로)
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "201", description = "마스터 추가 완료", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "MASTER4091: 같은 이름 또는 활성 별칭의 마스터가 이미 있음",
                    content = @Content(mediaType = "application/json", examples = @ExampleObject(value = """
                            {"isSuccess":false,"code":"MASTER4091","message":"같은 이름이나 별칭의 마스터가 이미 있습니다.",
                             "result":{"type":"tech","code":"S0012","name":"Spring Boot","matchedBy":"alias"}}
                            """)))
    })
    @PostMapping
    public ResponseEntity<ApiResponse<MasterCreateResponse>> create(
            @Valid @RequestBody MasterCreateRequest request,
            Authentication authentication) {
        MasterCreateResponse result = masterEditService.create(authentication.getName(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.onSuccess(result));
    }
}
