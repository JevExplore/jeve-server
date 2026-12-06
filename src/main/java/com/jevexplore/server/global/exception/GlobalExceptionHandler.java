package com.jevexplore.server.global.exception;

import com.jevexplore.server.global.response.ApiResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * 컨트롤러·서비스 예외를 ApiResponse 형식으로 바꿈.
 * Security 필터에서 막힌 401/403은 여기까지 안 오고 global/security의 ApiSecurityErrorHandler가 처리함
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Object>> handleApiException(ApiException e) {
        return ResponseEntity.status(e.getErrorStatus().getHttpStatus())
                .body(ApiResponse.onFailure(e.getErrorStatus(), e.getResult()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception e) {
        log.error("처리하지 못한 예외", e);
        return ResponseEntity.status(ErrorStatus.INTERNAL_SERVER_ERROR.getHttpStatus())
                .body(ApiResponse.onFailure(ErrorStatus.INTERNAL_SERVER_ERROR));
    }

    /**
     * Spring MVC 기본 예외(@Valid 실패, JSON 형식 오류, 없는 경로, 메서드 불일치 등).
     * Exception 핸들러만 두면 이것들까지 500이 되니 상태 코드에 맞는 code로 바꿔서 응답함
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        ErrorStatus errorStatus = switch (statusCode.value()) {
            case 404 -> ErrorStatus.NOT_FOUND;
            case 405 -> ErrorStatus.METHOD_NOT_ALLOWED;
            default -> statusCode.is5xxServerError() ? ErrorStatus.INTERNAL_SERVER_ERROR : ErrorStatus.BAD_REQUEST;
        };
        if (statusCode.is5xxServerError()) {
            log.error("처리하지 못한 예외", ex);
        }
        return ResponseEntity.status(errorStatus.getHttpStatus())
                .headers(headers)
                .body(ApiResponse.onFailure(errorStatus));
    }
}
