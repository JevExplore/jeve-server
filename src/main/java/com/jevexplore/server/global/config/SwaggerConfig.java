package com.jevexplore.server.global.config;

import com.jevexplore.server.global.exception.ErrorStatus;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

/** Swagger UI 우측 상단 Authorize에 access token을 넣으면 모든 요청에 Bearer 헤더가 붙음 */
@Configuration
public class SwaggerConfig {

    private static final String BEARER_AUTH = "bearerAuth";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info().title("JevE API").version("v1").description(description()))
                .components(new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }

    /**
     * 데이터 없는 응답(로그아웃, 비밀번호 초기화 등)의 result는 늘 null. type: object + nullable만 두면 {}도 맞는 값이 돼서
     * enum [null]로 null만 허용. nullable도 여기서만 붙임 (공통 필드에 두면 객체를 주는 응답까지 null 허용이 됨)
     */
    @Bean
    public OpenApiCustomizer voidResultSchema() {
        return api -> {
            if (api.getComponents() == null || api.getComponents().getSchemas() == null) {
                return;
            }
            Schema<?> response = api.getComponents().getSchemas().get("ApiResponseVoid");
            if (response != null && response.getProperties() != null && response.getProperties().get("result") != null) {
                Schema<?> result = response.getProperties().get("result");
                result.setNullable(true);
                result.setEnum(Collections.singletonList(null));
            }
        };
    }

    /** 첫 화면 설명. 에러 코드 표는 ErrorStatus에서 만들어서 코드와 안 어긋남 */
    static String description() {
        String errors = Arrays.stream(ErrorStatus.values())
                .map(e -> "| " + e.getHttpStatus().value() + " | `" + e.getCode() + "` | " + e.getMessage() + " |")
                .collect(Collectors.joining("\n"));
        return """
                ## 공통 응답
                `/api/v1/**`가 JSON 본문을 주면 늘 `{ "isSuccess": true, "code": "COMMON200", "message": "성공입니다.", "result": ... }` 모양. HEAD, CORS 사전 요청(OPTIONS)은 본문이 없음.
                실패면 isSuccess false, code로 구분. result는 null (MASTER4091만 겹친 마스터를 result에 줌).
                ingress·프록시 오류(502, 504 HTML 등)는 이 본문이 없음 → 응답은 읽히는데 본문이 이 형식이 아니면 HTTP 상태로 처리.
                CORS로 막히면(허용 안 된 출처) 브라우저가 상태 코드도 안 보여 줌 → fetch가 던지는 네트워크 오류로 처리

                ## 인증
                - 로그인(`POST /api/v1/auth/login`) 응답의 `result.accessToken`을 오른쪽 위 Authorize에 넣으면 인증이 필요한 요청에 Bearer가 붙음. 로그인·재발급·로그아웃은 Bearer 없이 호출
                - refresh token은 `refresh_token` 쿠키(HttpOnly, Secure, SameSite=Strict, Path=/api/v1/auth). body로는 안 옴
                - 쿠키가 SameSite=Strict라 프론트와 API가 같은 사이트여야 재발급이 됨. 배포 환경은 HTTPS, 로컬 `http://localhost`는 Chrome에서 확인 가능. 출처가 다르면 `CORS_ALLOWED_ORIGINS`에 프론트 출처를 넣고 로그인·재발급·로그아웃을 credentials include로 호출
                - 401 AUTH4003이면 refresh 한 번. 같은 refresh token은 한 번만 쓸 수 있어서 refresh를 겹쳐 부르면 한 요청만 성공하고 나머지는 401 AUTH4002일 수 있음. 여러 요청이 동시에 AUTH4003을 받으면 진행 중인 refresh 하나를 같이 기다림
                - 이미 바뀐(쓴) refresh token을 다시 보내면 401 AUTH4002. 교체 응답을 못 받아 이전 쿠키만 남았으면 10초 안에 다시 보내도 AUTH4002라 다시 로그인
                - 10초가 지나 다시 오면(쓴 기록은 refresh token 유효 기간만큼 남음. 기록이 지나면 AUTH4002만) 탈취로 보고 그 계정 refresh token을 전부 끊음 (다른 탭·기기도 다시 로그인). 기본 설정(`REFRESH_VERSION_ENABLED=true`)에서는 그 토큰이 계정의 지금 버전일 때만 끊고, 비밀번호 초기화 전 토큰이면 새 세션은 그대로 둠
                - 이렇게 계정 버전이 오르면 `ACCESS_VERSION_CHECK_ENABLED=true`일 때 다른 탭·기기의 access token도 다음 API 요청부터 401 AUTH4003 (refresh도 AUTH4002라 다시 로그인). 꺼져 있으면 access token은 만료까지 통함
                - refresh가 401 AUTH4002(쿠키 없음·만료·폐기)면 다시 로그인
                - `/api/v1/admin/**`은 ADMIN만. 로그인했는데 권한이 없으면 403 AUTH4004

                ## 규칙
                요청·응답 키는 camelCase, 시각은 ISO 8601(UTC).

                ## 에러 코드
                | HTTP | code | message |
                |---|---|---|
                """ + errors;
    }
}
