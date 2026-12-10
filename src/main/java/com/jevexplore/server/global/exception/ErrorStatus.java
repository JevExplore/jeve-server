package com.jevexplore.server.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** code는 도메인 + 4자리 번호. 새 에러는 도메인별로 묶어서 여기에 추가 */
@Getter
@RequiredArgsConstructor
public enum ErrorStatus {

    // 공통
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "COMMON400", "입력값이 올바르지 않습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON404", "요청한 API를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "COMMON405", "지원하지 않는 HTTP 메서드입니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "COMMON500", "서버 오류가 발생했습니다."),

    // 인증
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "AUTH4001", "아이디 또는 비밀번호가 올바르지 않습니다."),
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "AUTH4002", "다시 로그인해 주세요."),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "AUTH4003", "인증이 필요합니다."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "AUTH4004", "접근 권한이 없습니다."),
    LOGIN_TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "AUTH4291", "로그인 시도가 너무 많습니다. 잠시 후 다시 시도해 주세요."),

    // 계정 관리 (ADMIN)
    ACCOUNT_SELF_DEACTIVATION(HttpStatus.BAD_REQUEST, "ACCOUNT4001", "자기 계정은 막을 수 없습니다."),
    ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "ACCOUNT4041", "계정을 찾을 수 없습니다."),
    ACCOUNT_LOGIN_ID_DUPLICATED(HttpStatus.CONFLICT, "ACCOUNT4091", "이미 있는 아이디입니다."),
    ACCOUNT_LAST_ADMIN(HttpStatus.CONFLICT, "ACCOUNT4092", "마지막 관리자 계정은 막을 수 없습니다."),

    // 검토. 정규화 서버(jeve-jev) 응답 상태를 바꾼 것 (NormalizationApiClient)
    REVIEW_INVALID(HttpStatus.BAD_REQUEST, "REVIEW4001", "검토 결정 내용이 올바르지 않습니다."),
    REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, "REVIEW4041", "검토 카드나 원천 이력을 찾을 수 없습니다."),
    REVIEW_ALIAS_CONFLICT(HttpStatus.CONFLICT, "REVIEW4092", "별칭을 등록할 수 없어요. 사전 추가를 해제한 뒤 승인해 주세요."),
    REVIEW_CONFLICT(HttpStatus.CONFLICT, "REVIEW4091", "검토 카드가 바뀌었습니다. 최신 카드를 다시 열어 주세요."),
    REVIEW_UPSTREAM_FAILED(HttpStatus.BAD_GATEWAY, "REVIEW5021", "정규화 서버 호출에 실패했습니다. 다시 시도해 주세요."),

    // 검색. 검색 에이전트 오류 키를 바꾼 것 (SearchAgentClient)
    SEARCH_INVALID_PREVIOUS(HttpStatus.BAD_REQUEST, "SEARCH4001", "이어서 검색할 수 없습니다. 새 검색으로 다시 보내 주세요."),
    SEARCH_SESSION_NOT_FOUND(HttpStatus.NOT_FOUND, "SEARCH4041", "검색이 없거나 끝났습니다. 처음부터 다시 검색해 주세요."),
    SEARCH_NOT_FOUND(HttpStatus.NOT_FOUND, "SEARCH4042", "그래프에 없는 노드나 사람입니다."),
    SEARCH_HISTORY_NOT_FOUND(HttpStatus.NOT_FOUND, "SEARCH4043", "질문 기록을 찾을 수 없습니다."),
    SEARCH_HISTORY_NOT_REPLAYABLE(HttpStatus.CONFLICT, "SEARCH4091", "이 기록은 결과를 다시 열 수 없습니다. 같은 질문으로 다시 검색해 주세요."),
    SEARCH_PERIOD_UNAVAILABLE(HttpStatus.CONFLICT, "SEARCH4092", "이 결과는 기간을 골라 다시 볼 수 없습니다."),
    SEARCH_HISTORY_LINK_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH5031", "질문 기록을 잠시 이어 둘 수 없습니다. 잠시 뒤 다시 열어 주세요."),
    SEARCH_UPSTREAM_FAILED(HttpStatus.BAD_GATEWAY, "SEARCH5021", "검색 처리 중 외부 호출에 실패했습니다. 다시 시도해 주세요."),

    // 별칭 사전 편집 (ADMIN)
    DICTIONARY_MASTER_NOT_FOUND(HttpStatus.NOT_FOUND, "DICTIONARY4041", "대상 마스터 코드를 찾을 수 없습니다."),
    DICTIONARY_ALIAS_NOT_FOUND(HttpStatus.NOT_FOUND, "DICTIONARY4042", "활성 상태인 별칭을 찾을 수 없습니다."),
    DICTIONARY_ALIAS_CONFLICT(HttpStatus.CONFLICT, "DICTIONARY4091", "등록할 수 없거나 다른 코드에 이미 등록된 별칭입니다."),
    DICTIONARY_ALIAS_ALREADY_EXISTS(HttpStatus.CONFLICT, "DICTIONARY4092", "이미 등록된 별칭입니다."),

    // 마스터 추가 (ADMIN)
    MASTER_REFERENCE_NOT_FOUND(HttpStatus.NOT_FOUND, "MASTER4041", "고른 고객사·도메인·사업 묶음 코드를 찾을 수 없습니다."),
    MASTER_DUPLICATED(HttpStatus.CONFLICT, "MASTER4091", "같은 이름이나 별칭의 마스터가 이미 있습니다.");

    private final HttpStatus httpStatus;
    private final String code;
    private final String message;
}
