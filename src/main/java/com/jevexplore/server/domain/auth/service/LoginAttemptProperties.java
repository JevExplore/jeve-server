package com.jevexplore.server.domain.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * window 동안 아이디 + IP마다 maxAttempts번, 아이디 하나에 accountMaxAttempts번까지 로그인 시도.
 * 넘으면 그 window가 끝날 때까지 429
 */
@ConfigurationProperties(prefix = "app.auth.login-attempt")
public record LoginAttemptProperties(int maxAttempts, int accountMaxAttempts, Duration window) {

    /** 0이면 첫 요청부터 429, window가 1ms 미만이면 키가 바로 지워져서 제한이 안 걸림. 뜰 때 막음 */
    public LoginAttemptProperties {
        if (maxAttempts < 1 || accountMaxAttempts < 1) {
            throw new IllegalArgumentException("로그인 시도 상한은 1 이상이어야 합니다.");
        }
        if (window == null || window.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("로그인 제한 시간은 1ms 이상이어야 합니다.");
        }
    }
}
