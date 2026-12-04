package com.jevexplore.server.global.exception;

import lombok.Getter;

/** 서비스에서 던지면 GlobalExceptionHandler가 ErrorStatus의 상태 코드와 code로 응답함 */
@Getter
public class ApiException extends RuntimeException {

    private final ErrorStatus errorStatus;

    /** 실패 응답 result에 같이 줄 값 (겹친 마스터 등). 대부분 null */
    private final transient Object result;

    public ApiException(ErrorStatus errorStatus) {
        this(errorStatus, null);
    }

    public ApiException(ErrorStatus errorStatus, Object result) {
        super(errorStatus.getMessage());
        this.errorStatus = errorStatus;
        this.result = result;
    }
}
