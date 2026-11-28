package com.jevexplore.server.domain.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * window 동안 아이디 + IP마다 maxAttempts번, 아이디 하나에 accountMaxAttempts번까지 로그인 시도.
 * 넘으면 그 window가 끝날 때까지 429
 */
@ConfigurationProperties(prefix = "app.auth.login-attempt")
public record LoginAttemptProperties(int maxAttempts, int accountMaxAttempts, Duration window) {
}
