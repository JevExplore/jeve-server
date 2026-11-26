package com.jevexplore.server.domain.search.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** baseUrl이 비어 있어도 서버는 뜨고, 검색 API만 COMMON500으로 응답함 (에이전트 배포 전에도 기동되게) */
@ConfigurationProperties(prefix = "app.search-agent")
public record SearchAgentProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
}
