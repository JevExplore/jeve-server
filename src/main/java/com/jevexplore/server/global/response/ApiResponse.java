package com.jevexplore.server.global.response;

import com.jevexplore.server.global.exception.ErrorStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 모든 API 응답 형식. result 키는 항상 넣음 (데이터 없는 성공, 실패는 null. 실패 중 화면이 쓸 값이 있는 것만 result에 줌).
 * 목록은 result에 배열을 바로 넣지 말고 DTO로 감싸고, 비어 있으면 []로 보냄
 */
public record ApiResponse<T>(
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "성공 여부", example = "true")
        boolean isSuccess,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "COMMON200이면 성공. 실패 code는 Swagger 첫 화면 에러 코드 표", example = "COMMON200")
        String code,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "사람이 읽는 메시지", example = "성공입니다.")
        String message,
        // null 허용은 데이터 없는 응답(ApiResponseVoid)에만 SwaggerConfig에서 붙임. 여기 두면 객체를 주는 응답도 null 허용으로 나옴
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "응답 데이터. 데이터 없는 성공, 실패면 null")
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

    /** 실패인데 화면이 쓸 값이 있을 때만 (예: MASTER4091의 겹친 마스터) */
    public static <T> ApiResponse<T> onFailure(ErrorStatus errorStatus, T result) {
        return new ApiResponse<>(false, errorStatus.getCode(), errorStatus.getMessage(), result);
    }
}
