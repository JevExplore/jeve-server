package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.repository.LoginAttemptRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 비밀번호 대입 막기. 아이디 + IP마다 시도를 세고, 비밀번호를 비교하기 전에 먼저 한 번 올림.
 * 비교 뒤에 세면 동시에 여러 요청을 보냈을 때 다 같이 검사를 통과함.
 * IP만으로는 안 막음. dev는 ingress가 교육장 IP 몇 개만 받아서 IP 하나에 사용자가 여럿임
 */
@Slf4j
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(LoginAttemptProperties.class)
public class LoginAttemptLimiter {

    private final LoginAttemptRepository loginAttemptRepository;
    private final LoginAttemptProperties properties;

    /** 시도 한 번 쓰기. 이미 다 썼으면 429 (비밀번호가 맞아도) */
    public void acquire(String loginId, String clientIp) {
        long count = loginAttemptRepository.increment(keyHash(loginId, clientIp), properties.window());
        if (count > properties.maxAttempts()) {
            if (count == properties.maxAttempts() + 1L) {
                log.warn("로그인 시도 제한 걸림 ip={}", clientIp);
            }
            throw new ApiException(ErrorStatus.LOGIN_TOO_MANY_ATTEMPTS);
        }
    }

    /** 로그인 성공하면 센 횟수를 지움 */
    public void reset(String loginId, String clientIp) {
        loginAttemptRepository.delete(keyHash(loginId, clientIp));
    }

    private String keyHash(String loginId, String clientIp) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((loginId + "\n" + clientIp).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // SHA-256은 JDK에 항상 있음
        }
    }
}
