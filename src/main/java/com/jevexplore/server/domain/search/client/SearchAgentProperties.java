package com.jevexplore.server.domain.search.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * baseUrl이 비어 있어도 서버는 뜨고, 검색 API만 COMMON500으로 응답함 (에이전트 배포 전에도 기동되게).
 * internalToken은 에이전트가 Spring에서 온 요청인지 확인하는 값. 비어 있으면 헤더를 안 보냄 (로컬)
 */
@ConfigurationProperties(prefix = "app.search-agent")
public record SearchAgentProperties(String baseUrl, String internalToken, Duration connectTimeout,
                                    Duration readTimeout) {

    @Override
    public String toString() {
        return "SearchAgentProperties[baseUrl=" + baseUrl + ", internalToken=****, connectTimeout="
                + connectTimeout + ", readTimeout=" + readTimeout + "]";
    }
}
