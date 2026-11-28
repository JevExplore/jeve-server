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
 * 비밀번호 대입 막기. 비밀번호를 비교하기 전에 먼저 횟수를 올림 (비교 뒤에 세면 동시에 보낸 요청이 다 같이 통과함).
 * - 아이디 + IP: 평소 막는 기준 (5번)
 * - 아이디만: IP를 바꿔 가며 시도하는 경우의 상한 (20번). 클러스터 안에서 직접 부르면 X-Forwarded-For로 IP를 바꿀 수 있음
 * IP만으로는 안 막음. dev는 ingress가 교육장 IP 몇 개만 받아서 IP 하나에 사용자가 여럿임
 */
@Slf4j
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(LoginAttemptProperties.class)
public class LoginAttemptLimiter {

    private final LoginAttemptRepository loginAttemptRepository;
    private final LoginAttemptProperties properties;

    /** 시도 한 번 쓰기. 이미 다 썼으면 429 (비밀번호가 맞아도). 막힌 요청은 횟수에 안 들어감 */
    public void acquire(String loginId, String clientIp) {
        LoginAttemptRepository.Acquired acquired = loginAttemptRepository.acquire(
                ipKey(loginId, clientIp), accountKey(loginId),
                properties.maxAttempts(), properties.accountMaxAttempts(), properties.window());
        switch (acquired.result()) {
            case IP_LIMITED, ACCOUNT_LIMITED -> throw new ApiException(ErrorStatus.LOGIN_TOO_MANY_ATTEMPTS);
            case ALLOWED -> {
                // 이번 시도로 한도를 다 썼을 때 한 번만 남김 (다음 요청부터 막힘)
                if (acquired.ipCount() == properties.maxAttempts()) {
                    log.warn("로그인 시도 한도 다 씀 (아이디 + IP) ip={}", clientIp);
                }
                if (acquired.accountCount() == properties.accountMaxAttempts()) {
                    log.warn("로그인 시도 한도 다 씀 (아이디) ip={}", clientIp);
                }
            }
        }
    }

    /** 로그인 성공하면 센 횟수를 지움 */
    public void reset(String loginId, String clientIp) {
        loginAttemptRepository.delete(ipKey(loginId, clientIp));
        loginAttemptRepository.delete(accountKey(loginId));
    }

    private String ipKey(String loginId, String clientIp) {
        return sha256("ip\n" + loginId + "\n" + clientIp);
    }

    private String accountKey(String loginId) {
        return sha256("account\n" + loginId);
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // SHA-256은 JDK에 항상 있음
        }
    }
}
