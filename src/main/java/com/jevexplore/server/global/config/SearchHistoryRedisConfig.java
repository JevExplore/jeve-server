package com.jevexplore.server.global.config;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * 검색 세션 → 질문 기록 연결(#81)용 Redis. 검색할 때마다 키가 생겨서, 로그인·refresh token이 쓰는 Redis(noeviction)를
 * 같이 쓰면 메모리가 찼을 때 로그인까지 막힐 수 있음. SEARCH_HISTORY_REDIS_HOST를 주면 그 Redis로 따로 붙음.
 * 안 주면 지금처럼 기본 Redis를 같이 씀 (전용 Redis를 띄우기 전까지)
 * - 두 빈 다 defaultCandidate=false라 기본 RedisConnectionFactory·StringRedisTemplate 자동 설정과 인증 쪽 주입에 안 끼어듦
 */
@Configuration
public class SearchHistoryRedisConfig {

    public static final String TEMPLATE = "searchHistoryRedisTemplate";
    private static final String CONNECTION_FACTORY = "searchHistoryRedisConnectionFactory";

    @Bean(name = CONNECTION_FACTORY, defaultCandidate = false)
    @ConditionalOnExpression("!'${app.search.history-redis.host:}'.isBlank()")
    LettuceConnectionFactory searchHistoryRedisConnectionFactory(
            @Value("${app.search.history-redis.host}") String host,
            @Value("${app.search.history-redis.port:6379}") int port,
            @Value("${app.search.history-redis.password:}") String password,
            @Value("${app.search.history-redis.database:0}") int database,
            @Value("${spring.data.redis.connect-timeout:1s}") Duration connectTimeout,
            @Value("${spring.data.redis.timeout:2s}") Duration commandTimeout) {
        RedisStandaloneConfiguration server = new RedisStandaloneConfiguration(host, port);
        server.setDatabase(database);
        if (!password.isBlank()) {
            server.setPassword(password);
        }
        // 기본 Redis와 같은 시간 제한 (끊기면 2초 안에 실패하고 검색 결과는 기록 없이 감)
        LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                .commandTimeout(commandTimeout)
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder().connectTimeout(connectTimeout).build())
                        .build())
                .build();
        return new LettuceConnectionFactory(server, client);
    }

    @Bean(name = TEMPLATE, defaultCandidate = false)
    StringRedisTemplate searchHistoryRedisTemplate(
            @Qualifier(CONNECTION_FACTORY) ObjectProvider<LettuceConnectionFactory> separate,
            StringRedisTemplate shared) {
        LettuceConnectionFactory factory = separate.getIfAvailable();
        return factory == null ? shared : new StringRedisTemplate(factory);
    }
}
