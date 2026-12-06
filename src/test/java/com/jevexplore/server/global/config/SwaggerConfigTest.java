package com.jevexplore.server.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** .env의 SWAGGER_ENABLED와 상관없이 켠 상태로 확인 */
@SpringBootTest(properties = "springdoc.api-docs.enabled=true")
@AutoConfigureMockMvc
class SwaggerConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void 토큰_없이_API_문서를_볼_수_있다() throws Exception {
        mockMvc.perform(get("/api/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
    }

    @Test
    void 토큰_없이_부르는_auth_API에는_Bearer_요구가_없다() throws Exception {
        mockMvc.perform(get("/api/v3/api-docs"))
                .andExpect(jsonPath("$.security[0].bearerAuth").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/refresh'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/logout'].post.security").isEmpty());
    }

    @Test
    void 컨트롤러와_API_이름이_한글로_나온다() throws Exception {
        mockMvc.perform(get("/api/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.tags[0]").value("인증"))
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.summary").value("로그인"));
    }

    @Test
    void 첫_화면_설명에_에러_코드가_전부_있다() throws Exception {
        String description = com.jayway.jsonpath.JsonPath.read(
                mockMvc.perform(get("/api/v3/api-docs")).andReturn().getResponse().getContentAsString(),
                "$.info.description");
        for (com.jevexplore.server.global.exception.ErrorStatus status
                : com.jevexplore.server.global.exception.ErrorStatus.values()) {
            // 상태·코드·메시지가 같은 줄에 있어야 함
            String row = "| %d | `%s` | %s |".formatted(
                    status.getHttpStatus().value(), status.getCode(), status.getMessage());
            org.assertj.core.api.Assertions.assertThat(description.lines()).contains(row);
        }
    }

    @Test
    void OpenAPI_30으로_내서_nullable이_그대로_나온다() throws Exception {
        mockMvc.perform(get("/api/v3/api-docs"))
                .andExpect(jsonPath("$.openapi").value(org.hamcrest.Matchers.startsWith("3.0")))
                .andExpect(jsonPath("$.components.schemas.LoginRequest.properties.remember.nullable").value(true))
                // 데이터 없는 응답(로그아웃 등)은 result 키가 늘 있고 null
                .andExpect(jsonPath("$.components.schemas.ApiResponseVoid.required").value(
                        org.hamcrest.Matchers.hasItems("isSuccess", "code", "message", "result")))
                // OpenAPI 3.0 nullable은 type이 같이 있어야 먹음
                .andExpect(jsonPath("$.components.schemas.ApiResponseVoid.properties.result.type").value("object"))
                .andExpect(jsonPath("$.components.schemas.ApiResponseVoid.properties.result.nullable").value(true))
                // {}가 맞는 값이 안 되게 null만
                .andExpect(jsonPath("$.components.schemas.ApiResponseVoid.properties.result.enum.length()").value(1))
                .andExpect(jsonPath("$.components.schemas.ApiResponseVoid.properties.result.enum[0]").value(org.hamcrest.Matchers.nullValue()))
                // 데이터 있는 성공 응답은 $ref만 (null 허용으로 안 나감)
                .andExpect(jsonPath("$.components.schemas.ApiResponseLoginResponse.properties.result['$ref']")
                        .value("#/components/schemas/LoginResponse"))
                .andExpect(jsonPath("$.components.schemas.ApiResponseLoginResponse.properties.result.nullable").doesNotExist())
                // 인라인 객체로 나오는 응답(검토 열기·결정, 그래프 질의)도 null 허용이 아님
                .andExpect(jsonPath("$.components.schemas.ApiResponseMapStringObject.properties.result").exists())
                .andExpect(jsonPath("$.components.schemas.ApiResponseMapStringObject.properties.result.nullable").doesNotExist());
    }

    @Test
    void 마스터_추가는_201과_409_응답이_명세에_있다() throws Exception {
        mockMvc.perform(get("/api/v3/api-docs"))
                .andExpect(jsonPath("$.paths['/api/v1/admin/masters'].post.responses['201']").exists())
                // 실제로는 201만 나가서 기본 200은 명세에 없어야 함
                .andExpect(jsonPath("$.paths['/api/v1/admin/masters'].post.responses['200']").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/admin/masters'].post.responses['201'].content['*/*'].schema['$ref']")
                        .value(org.hamcrest.Matchers.containsString("ApiResponseMasterCreateResponse")))
                .andExpect(jsonPath("$.paths['/api/v1/admin/masters'].post.responses['409'].description")
                        .value(org.hamcrest.Matchers.startsWith("MASTER4091")))
                .andExpect(jsonPath("$.paths['/api/v1/admin/masters'].post.responses['409'].content['application/json'].example.code")
                        .value("MASTER4091"))
                .andExpect(jsonPath("$.paths['/api/v1/admin/masters'].post.responses['409'].content['application/json'].example.result.matchedBy")
                        .value("alias"));
    }

    @Test
    void 토큰_없이_Swagger_UI가_열린다() throws Exception {
        mockMvc.perform(get("/api/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void Swagger_진입_주소에서_UI와_API_문서_주소로_이어진다() throws Exception {
        mockMvc.perform(get("/api/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/api/swagger-ui/index.html"));

        mockMvc.perform(get("/api/v3/api-docs/swagger-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.url").value("/api/v3/api-docs"));
    }
}
