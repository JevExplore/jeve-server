package com.jevexplore.server.domain.auth.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(schema = "auth", name = "app_user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "login_id", nullable = false, unique = true, length = 100)
    private String loginId;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "user_role", nullable = false, length = 20)
    private UserRole userRole;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    /** 막기, 비밀번호 초기화 때 +1. 재발급 때 토큰에 저장된 버전과 다르면 거절 (#47) */
    @Column(name = "refresh_version", nullable = false)
    private long refreshVersion;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static AppUser create(String loginId, String passwordHash, String displayName, UserRole userRole) {
        AppUser user = new AppUser();
        Instant now = Instant.now();
        user.loginId = loginId;
        user.passwordHash = passwordHash;
        user.displayName = displayName;
        user.userRole = userRole;
        user.active = true;
        user.createdAt = now;
        user.updatedAt = now;
        return user;
    }

    /** 계정은 지우지 않고 막음 (검토 이력이 user_id를 가리키기 때문) */
    public void deactivate() {
        this.active = false;
        this.updatedAt = Instant.now();
    }

    /** 지금까지 나간 refresh token을 전부 못 쓰게 함 */
    public void invalidateRefreshTokens() {
        this.refreshVersion++;
        this.updatedAt = Instant.now();
    }

    public void activate() {
        this.active = true;
        this.updatedAt = Instant.now();
    }

    public void changePasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
        this.updatedAt = Instant.now();
    }

    public void changeRole(UserRole userRole) {
        this.userRole = userRole;
        this.updatedAt = Instant.now();
    }
}
