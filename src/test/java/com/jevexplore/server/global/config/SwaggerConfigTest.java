package com.jevexplore.server.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
    void 토큰_없이_Swagger_UI가_열린다() throws Exception {
        mockMvc.perform(get("/api/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
