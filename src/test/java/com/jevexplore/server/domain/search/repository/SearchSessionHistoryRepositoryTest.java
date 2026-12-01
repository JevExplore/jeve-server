package com.jevexplore.server.domain.search.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Redis가 끊겨도 이미 끝난 검색을 실패로 만들지 않음 (#81) */
class SearchSessionHistoryRepositoryTest {

    @Test
    void Redis가_끊기면_저장은_넘어가고_조회는_예외로_알린다() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));
        SearchSessionHistoryRepository repository = new SearchSessionHistoryRepository(redis, Duration.ofHours(1));
        UUID userId = UUID.randomUUID();

        assertThatCode(() -> repository.save("s-1", userId, new HistoryLink(UUID.randomUUID(), 1))).doesNotThrowAnyException();
        // 빈 값으로 주면 '연결 없음'과 구분이 안 돼서 이어 묻기가 새 기록으로 갈라짐
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> repository.find("s-1", userId))
                .isInstanceOf(RedisConnectionFailureException.class);
    }

    @Test
    void 세션_ID가_비었으면_Redis를_안_보고_empty() {
        // Redis가 끊겨 있어도 예외가 아니라 empty (새 질문으로 처리돼서 기록이 남음)
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));
        SearchSessionHistoryRepository repository = new SearchSessionHistoryRepository(redis, Duration.ofHours(1));
        UUID userId = UUID.randomUUID();

        org.assertj.core.api.Assertions.assertThat(repository.find("", userId)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(repository.find("   ", userId)).isEmpty();
        org.assertj.core.api.Assertions.assertThat(repository.find(null, userId)).isEmpty();
    }

    @Test
    void TTL이_0이나_음수면_시작할_때_막는다() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new SearchSessionHistoryRepository(redis, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new SearchSessionHistoryRepository(redis, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
