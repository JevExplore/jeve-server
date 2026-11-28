package com.jevexplore.server.domain.search.repository;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Redis가 끊겨도 이미 끝난 검색을 실패로 만들지 않음 (#81) */
class SearchSessionHistoryRepositoryTest {

    @Test
    void Redis가_끊기면_저장은_넘어가고_조회는_빈_값() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new RedisConnectionFailureException("down"));
        SearchSessionHistoryRepository repository = new SearchSessionHistoryRepository(redis, Duration.ofHours(1));
        UUID userId = UUID.randomUUID();

        assertThatCode(() -> repository.save("s-1", userId, UUID.randomUUID())).doesNotThrowAnyException();
        assertThat(repository.find("s-1", userId)).isEmpty();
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
