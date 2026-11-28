package com.jevexplore.server.domain.review.client;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 정규화 서버(jeve-jev FastAPI) 내부 호출 설정. baseUrl이 비어 있어도 서버는 뜨고 검토 API만 COMMON500 (배포 전에도 기동되게).
 * internalToken은 정규화 서버가 Spring에서 온 요청인지 확인하는 값 (검색 에이전트와 같은 INTERNAL_API_TOKEN)
 */
@ConfigurationProperties(prefix = "app.normalization-api")
public record NormalizationApiProperties(String baseUrl, String internalToken, Duration connectTimeout,
                                         Duration readTimeout) {

    @Override
    public String toString() {
        return "NormalizationApiProperties[baseUrl=" + baseUrl + ", internalToken=****, connectTimeout="
                + connectTimeout + ", readTimeout=" + readTimeout + "]";
    }
}
