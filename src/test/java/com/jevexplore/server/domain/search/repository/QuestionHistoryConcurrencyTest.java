package com.jevexplore.server.domain.search.repository;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.search.repository.QuestionHistoryRepository.StoredQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 여러 탭이 같은 결과에서 동시에 이어 물어도 질문이 빠지거나 섞이지 않는지 (#184).
 * 각 요청이 따로 커밋해야 해서 @Transactional 없이 돌리고 끝나면 넣은 행을 지움
 */
@SpringBootTest
class QuestionHistoryConcurrencyTest {

    private static final int TABS = 6;

    @Autowired
    private QuestionHistoryRepository repository;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID userId;

    @BeforeEach
    void setUp() {
        userId = appUserRepository.saveAndFlush(
                AppUser.create("history-branch-user", "unused-hash", "질문 기록 테스트", UserRole.USER)).getUserId();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM search.query_history WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM auth.app_user WHERE user_id = ?", userId);
    }

    @Test
    void 같은_단계에서_동시에_이어_물어도_모두_다른_단계로_남는다() throws Exception {
        UUID historyId = repository.create(userId, "처음", 100);
        List<Callable<Integer>> asks = IntStream.range(0, TABS)
                .<Callable<Integer>>mapToObj(tab -> () -> repository
                        .appendFollowup(historyId, userId, 1, "탭 " + tab, tab, null).orElseThrow())
                .toList();
        // 단계 번호 → 그 단계로 저장된 탭
        int[] tabOfStep = new int[TABS + 2];
        try (var pool = Executors.newFixedThreadPool(TABS)) {
            var done = pool.invokeAll(asks);
            for (int tab = 0; tab < TABS; tab++) {
                tabOfStep[done.get(tab).get()] = tab;
            }
        }

        StoredQuery stored = repository.findStoredQuery(historyId, userId).orElseThrow();
        assertThat(stored.lastStep()).isEqualTo(TABS + 1);
        for (int step = 2; step <= TABS + 1; step++) {
            assertThat(stored.parentOf(step)).isEqualTo(1);
            assertThat(stored.questionsTo(step)).containsExactly("처음", "탭 " + tabOfStep[step]);
            // 질문과 결과 인원이 같은 단계에 저장됨
            assertThat(stored.step(step).resultCount()).isEqualTo(tabOfStep[step]);
        }
        assertThat(stored.step(1).resultCount()).isEqualTo(100);
    }

    @Test
    void 없는_단계나_떨어진_세션에서는_붙지_않는다() {
        UUID historyId = repository.create(userId, "처음", 1);

        assertThat(repository.appendFollowup(historyId, userId, 2, "없는 단계", 1, null)).isEmpty();
        assertThat(repository.appendFollowup(historyId, userId, HistoryLink.DETACHED, "떨어진 세션", 1, null)).isEmpty();
        assertThat(repository.appendFollowup(historyId, UUID.randomUUID(), 1, "남의 기록", 1, null)).isEmpty();
        assertThat(repository.findStoredQuery(historyId, userId).orElseThrow().lastStep()).isEqualTo(1);
    }
}
