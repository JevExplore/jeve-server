package com.jevexplore.server.domain.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** 아이디 + IP마다 window 동안 maxAttempts번까지 로그인 시도. 넘으면 window가 끝날 때까지 429 */
@ConfigurationProperties(prefix = "app.auth.login-attempt")
public record LoginAttemptProperties(int maxAttempts, Duration window) {
}
