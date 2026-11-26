package com.jevexplore.server.global.response;

import com.jevexplore.server.global.exception.ErrorStatus;

/**
 * 모든 API 응답 형식. result 키는 항상 넣음 (데이터 없는 성공, 실패는 null).
 * 목록은 result에 배열을 바로 넣지 말고 DTO로 감싸고, 비어 있으면 []로 보냄
 */
public record ApiResponse<T>(
        boolean isSuccess,
        String code,
        String message,
        T result
) {

    private static final String SUCCESS_CODE = "COMMON200";
    private static final String SUCCESS_MESSAGE = "성공입니다.";

    public static <T> ApiResponse<T> onSuccess(T result) {
        return new ApiResponse<>(true, SUCCESS_CODE, SUCCESS_MESSAGE, result);
    }

    public static ApiResponse<Void> onFailure(ErrorStatus errorStatus) {
        return new ApiResponse<>(false, errorStatus.getCode(), errorStatus.getMessage(), null);
    }
}
