package com.jevexplore.server.global.exception;

import lombok.Getter;

/** 서비스에서 던지면 GlobalExceptionHandler가 ErrorStatus의 상태 코드와 code로 응답함 */
@Getter
public class ApiException extends RuntimeException {

    private final ErrorStatus errorStatus;

    public ApiException(ErrorStatus errorStatus) {
        super(errorStatus.getMessage());
        this.errorStatus = errorStatus;
    }
}
