package com.jevexplore.server.domain.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;

/**
 * 초기 관리자 계정 설정 (#29). 아이디가 비어 있으면 꺼짐 (local, 테스트 기본값).
 * dev는 jeve-server-bootstrap-admin Secret에서 받는다. 비밀번호는 레포, 로그에 남기지 않는다
 */
@ConfigurationProperties(prefix = "app.bootstrap-admin")
public record AdminBootstrapProperties(String loginId, String password, String displayName) {

    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final int BCRYPT_MAX_BYTES = 72;
    private static final int MAX_LOGIN_ID_LENGTH = 100;

    public AdminBootstrapProperties {
        loginId = loginId == null ? "" : loginId.trim();
        displayName = displayName == null || displayName.isBlank() ? "관리자" : displayName.trim();
        if (!loginId.isEmpty()) {
            // 켜져 있는데 값이 이상하면 뜰 때 바로 막음 (롤아웃이 실패해도 예전 파드가 계속 서비스함)
            if (loginId.length() > MAX_LOGIN_ID_LENGTH) {
                throw new IllegalStateException("BOOTSTRAP_ADMIN_LOGIN_ID는 100자 이하여야 합니다.");
            }
            if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
                throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD는 12자 이상이어야 합니다.");
            }
            if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
                throw new IllegalStateException("BOOTSTRAP_ADMIN_PASSWORD는 72바이트 이하여야 합니다.");
            }
        }
    }

    public boolean enabled() {
        return !loginId.isEmpty();
    }

    @Override
    public String toString() {
        return "AdminBootstrapProperties[loginId=" + loginId + ", password=****, displayName=" + displayName + "]";
    }
}
