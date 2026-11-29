package com.jevexplore.server.domain.search.controller;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository;
import com.jevexplore.server.global.security.JwtProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 질문 기록 목록·이름 변경·고정·지우기 (#81) */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class QuestionHistoryControllerTest {

    private static final String API = "/api/v1/search/histories";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private QuestionHistoryRepository repository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtProvider jwtProvider;

    private AppUser user;
    private String token;

    @BeforeEach
    void setUp() {
        user = appUserRepository.saveAndFlush(AppUser.create("history-test-user", "unused-hash", "기록 테스트", UserRole.USER));
        token = jwtProvider.createAccessToken(user.getUserId(), "USER", user.getRefreshVersion());
    }

    @Test
    void 내_기록만_최근_순으로_준다() throws Exception {
        UUID older = repository.create(user.getUserId(), "먼저 물은 질문", 3);
        UUID newer = repository.create(user.getUserId(), "나중에 물은 질문", null);
        touch(older, "2026-11-01T00:00:00Z");
        touch(newer, "2026-11-02T00:00:00Z");
        AppUser other = appUserRepository.saveAndFlush(AppUser.create("history-other", "unused-hash", "다른 사람", UserRole.USER));
        repository.create(other.getUserId(), "남의 질문", 1);

        mockMvc.perform(get(API).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.histories.length()").value(2))
                .andExpect(jsonPath("$.result.histories[0].historyId").value(newer.toString()))
                .andExpect(jsonPath("$.result.histories[0].title").value("나중에 물은 질문"))
                .andExpect(jsonPath("$.result.histories[0].resultCount").value(nullValue()))
                .andExpect(jsonPath("$.result.histories[1].question").value("먼저 물은 질문"))
                .andExpect(jsonPath("$.result.histories[1].pinned").value(false))
                .andExpect(jsonPath("$.result.histories[1].resultCount").value(3))
                .andExpect(jsonPath("$.result.histories[1].askedAt").isNotEmpty());
    }

    @Test
    void 이름을_바꾸고_고정해도_질문과_순서는_그대로() throws Exception {
        UUID id = repository.create(user.getUserId(), "SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람", 3);
        touch(id, "2026-11-01T00:00:00Z");

        patchHistory(id, "{\"title\": \"  SOFA AWS  \", \"pinned\": true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.title").value("SOFA AWS"))
                .andExpect(jsonPath("$.result.question").value("SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람"))
                .andExpect(jsonPath("$.result.pinned").value(true))
                .andExpect(jsonPath("$.result.updatedAt").value("2026-11-01T00:00:00Z"));

        // 고정만 풀면 이름은 그대로
        patchHistory(id, "{\"pinned\": false}")
                .andExpect(jsonPath("$.result.title").value("SOFA AWS"))
                .andExpect(jsonPath("$.result.pinned").value(false));

        // 빈 이름이면 처음 질문으로 되돌림
        patchHistory(id, "{\"title\": \"   \"}")
                .andExpect(jsonPath("$.result.title").value("SOFA 사업을 함께 한 사람 중 AWS를 써 본 사람"));
    }

    @Test
    void 바꿀_칸이_없거나_이름이_60자를_넘으면_400() throws Exception {
        UUID id = repository.create(user.getUserId(), "질문", null);

        patchHistory(id, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON400"));
        patchHistory(id, "{\"title\": \"" + "가".repeat(61) + "\"}").andExpect(status().isBadRequest());
        patchHistory(id, "{\"title\": \"a\\u0000b\"}").andExpect(status().isBadRequest());
        // 앞뒤 공백을 빼고 60자면 통과
        patchHistory(id, "{\"title\": \"  " + "가".repeat(60) + "  \"}").andExpect(status().isOk());
        // 이모지는 UTF-16으로 2칸이지만 DB 기준 1글자. 60개는 통과, 61개는 400
        patchHistory(id, "{\"title\": \"" + "😀".repeat(60) + "\"}").andExpect(status().isOk());
        patchHistory(id, "{\"title\": \"" + "😀".repeat(61) + "\"}").andExpect(status().isBadRequest());
    }

    @Test
    void 지우면_목록에서_빠지고_다시_지우거나_바꾸면_404() throws Exception {
        UUID id = repository.create(user.getUserId(), "지울 질문", null);

        mockMvc.perform(delete(API + "/" + id).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(nullValue()));
        mockMvc.perform(get(API).header("Authorization", bearer()))
                .andExpect(jsonPath("$.result.histories.length()").value(0));

        mockMvc.perform(delete(API + "/" + id).header("Authorization", bearer()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SEARCH4043"));
        patchHistory(id, "{\"pinned\": true}").andExpect(status().isNotFound());
    }

    @Test
    void 남의_기록은_바꾸거나_지울_수_없다() throws Exception {
        AppUser other = appUserRepository.saveAndFlush(AppUser.create("history-other2", "unused-hash", "다른 사람", UserRole.USER));
        UUID othersId = repository.create(other.getUserId(), "남의 질문", null);

        patchHistory(othersId, "{\"pinned\": true}").andExpect(status().isNotFound());
        mockMvc.perform(delete(API + "/" + othersId).header("Authorization", bearer()))
                .andExpect(status().isNotFound());
        assertThat(repository.findVisible(othersId, other.getUserId())).get()
                .satisfies(row -> assertThat(row.pinned()).isFalse());
    }

    @Test
    void 토큰이_없으면_401() throws Exception {
        mockMvc.perform(get(API)).andExpect(status().isUnauthorized());
    }

    private ResultActions patchHistory(UUID id, String body) throws Exception {
        return mockMvc.perform(patch(API + "/" + id)
                .header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private void touch(UUID id, String at) {
        jdbcTemplate.update("UPDATE search.query_history SET updated_at = CAST(? AS timestamptz) WHERE history_id = ?",
                at, id);
    }

    private String bearer() {
        return "Bearer " + token;
    }
}
