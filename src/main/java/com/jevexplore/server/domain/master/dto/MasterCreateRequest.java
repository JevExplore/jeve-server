package com.jevexplore.server.domain.master.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 마스터 추가 요청 (#150). type마다 쓰는 칸이 다르고, 그 type에 없는 칸은 무시함.
 * 글자 수 한도는 칸마다 테이블 길이에 맞춰 서비스에서 다시 봄 (이름은 project 300, client 200, tech 100, role 50)
 */
@Schema(description = "마스터 추가. 종류별 필수 칸: project = name·clientId·domainId·contractStart·contractEnd (programId 선택), "
        + "client = name·displayName·domainId (abbr 선택), tech = name·category, role = name·roleGroup (fullName·koName 선택)")
public record MasterCreateRequest(
        @Schema(description = "종류", allowableValues = {"client", "project", "tech", "role"}, example = "project")
        @NotBlank @Size(max = 20) String type,
        @Schema(description = "이름. 고객사는 정식 이름(DART 공시명)", example = "KB손해보험 보상 시스템 고도화")
        @NotBlank @Size(max = 300) String name,
        @Schema(description = "client: 화면에 보일 이름", example = "KB손해보험")
        @Size(max = 200) String displayName,
        @Schema(description = "client 선택: 약어 (30자)", example = "KBI")
        @Size(max = 30) String abbr,
        @Schema(description = "client · project: 도메인 코드", example = "D0008")
        @Size(max = 10) String domainId,
        @Schema(description = "project: 고객사 코드", example = "C0047")
        @Size(max = 10) String clientId,
        @Schema(description = "project 선택: 사업 묶음 코드", example = "B0012")
        @Size(max = 10) String programId,
        @Schema(description = "project: 계약 시작일", example = "2026-01-01")
        LocalDate contractStart,
        @Schema(description = "project: 계약 종료일 (시작일과 같거나 뒤)", example = "2026-12-31")
        LocalDate contractEnd,
        @Schema(description = "tech: 분류 (100자)", example = "Backend Framework")
        @Size(max = 100) String category,
        @Schema(description = "role: 그룹 (10자. 지금 값은 관리·설계·실무·자문·품질)", example = "관리")
        @Size(max = 10) String roleGroup,
        @Schema(description = "role 선택: 전체 이름 (100자)", example = "Project Manager")
        @Size(max = 100) String fullName,
        @Schema(description = "role 선택: 한글 이름 (100자)", example = "프로젝트관리자")
        @Size(max = 100) String koName
) {
}
