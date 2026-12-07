package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 마스터 추가 요청 (#150). type마다 쓰는 칸이 다르고, 그 type에 없는 칸은 무시함.
 * 글자 수 한도는 앞뒤 공백을 뺀 뒤 글자(코드 포인트) 수로 서비스에서 봄. 칸마다 테이블 길이 (이름은 project 300, client 200, tech 100, role 50).
 * 여기서 @Size로 먼저 막으면 공백을 빼면 들어갈 값도 400이 돼서 type 말고는 안 붙임.
 * 날짜도 문자열로 받고 project일 때만 해석함 (LocalDate로 받으면 tech 요청에 잘못된 날짜가 섞여도 400)
 */
@Schema(description = "마스터 추가. 종류별 필수 칸: project = name·clientId·domainId·contractStart·contractEnd (programId 선택), "
        + "client = name·displayName·domainId (abbr 선택), tech = name·category, role = name·roleGroup (fullName·koName 선택)")
public record MasterCreateRequest(
        @Schema(description = "종류", allowableValues = {"client", "project", "tech", "role"}, example = "project")
        @NotBlank @Size(max = 20) String type,
        @Schema(description = "이름. 고객사는 정식 이름(DART 공시명)", example = "KB손해보험 보상 시스템 고도화")
        @NotBlank String name,
        @Schema(description = "client: 화면에 보일 이름", example = "KB손해보험", maxLength = 200)
        String displayName,
        @Schema(description = "client 선택: 약어 (30자)", example = "KBI", maxLength = 30)
        String abbr,
        @Schema(description = "client · project: 도메인 코드", example = "D0008", maxLength = 10)
        String domainId,
        @Schema(description = "project: 고객사 코드", example = "C0047", maxLength = 10)
        String clientId,
        @Schema(description = "project 선택: 사업 묶음 코드", example = "B0012", maxLength = 10)
        String programId,
        @Schema(description = "project: 계약 시작일 (YYYY-MM-DD)", type = "string", format = "date", example = "2026-01-01")
        String contractStart,
        @Schema(description = "project: 계약 종료일 (YYYY-MM-DD, 시작일과 같거나 뒤)", type = "string", format = "date", example = "2026-12-31")
        String contractEnd,
        @Schema(description = "tech: 분류 (100자)", example = "Backend Framework", maxLength = 100)
        String category,
        @Schema(description = "role: 그룹 (10자. 지금 값은 관리·설계·실무·자문·품질)", example = "관리", maxLength = 10)
        String roleGroup,
        @Schema(description = "role 선택: 전체 이름 (100자)", example = "Project Manager", maxLength = 100)
        String fullName,
        @Schema(description = "role 선택: 한글 이름 (100자)", example = "프로젝트관리자", maxLength = 100)
        String koName
) {
}
