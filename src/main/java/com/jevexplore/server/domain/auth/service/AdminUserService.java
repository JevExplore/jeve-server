package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.AdminUserCreateRequest;
import com.jevexplore.server.domain.auth.dto.AdminUserListResponse;
import com.jevexplore.server.domain.auth.dto.AdminUserResponse;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * ADMIN이 쓰는 계정 관리 (#47). 회원가입 없이 여기서만 계정을 만든다.
 * 계정은 지우지 않고 막는다 (검토 이력이 user_id를 가리킴). 비밀번호는 로그에 안 남김
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminUserService {

    /** BCrypt는 72바이트까지만 씀 */
    private static final int BCRYPT_MAX_BYTES = 72;

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;

    @Transactional(readOnly = true)
    public AdminUserListResponse list() {
        return new AdminUserListResponse(
                appUserRepository.findAllByOrderByCreatedAtAsc().stream().map(AdminUserResponse::from).toList());
    }

    @Transactional
    public AdminUserResponse create(UUID actorId, AdminUserCreateRequest request) {
        String loginId = request.loginId().trim();
        if (appUserRepository.findByLoginId(loginId).isPresent()) {
            throw new ApiException(ErrorStatus.ACCOUNT_LOGIN_ID_DUPLICATED);
        }
        AppUser user = AppUser.create(loginId, encode(request.password()), request.displayName().trim(),
                request.role());
        try {
            // 같은 아이디를 동시에 만들면 한쪽은 login_id UNIQUE에 막힘
            appUserRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ErrorStatus.ACCOUNT_LOGIN_ID_DUPLICATED);
        }
        log.info("계정 생성 actor={} userId={} role={}", actorId, user.getUserId(), user.getUserRole());
        return AdminUserResponse.from(user);
    }

    /** 막으면 그 계정의 refresh token도 전부 폐기. access token은 요청마다 DB에서 활성 여부를 봐서 바로 막힘 */
    @Transactional
    public AdminUserResponse changeActive(UUID actorId, UUID userId, boolean active) {
        if (!active && actorId.equals(userId)) {
            throw new ApiException(ErrorStatus.ACCOUNT_SELF_DEACTIVATION);
        }
        // 막을 때는 활성 ADMIN 행을 user_id 순서로 먼저 잠그고 대상 행을 잠금. 잠그는 순서를 항상 같게 해서
        // 두 관리자가 서로를 동시에 막아도 교착 없이 한쪽이 기다렸다가 1명 남은 걸 봄
        List<AppUser> activeAdmins = active ? List.of() : appUserRepository.lockActiveByRole(UserRole.ADMIN);
        AppUser user = lock(userId);
        if (active) {
            user.activate();
        } else if (user.isActive()) {
            if (user.getUserRole() == UserRole.ADMIN && activeAdmins.size() <= 1) {
                throw new ApiException(ErrorStatus.ACCOUNT_LAST_ADMIN);
            }
            user.deactivate();
            user.invalidateRefreshTokens();
            revokeTokensAfterCommit(userId);
        }
        log.info("계정 {} actor={} userId={}", active ? "활성화" : "비활성화", actorId, userId);
        return AdminUserResponse.from(user);
    }

    /** 바꾸면 그 계정의 refresh token 전부 폐기 (다른 브라우저에 남은 로그인도 끊김) */
    @Transactional
    public void resetPassword(UUID actorId, UUID userId, String password) {
        // BCrypt(약 100ms)는 행을 잠그기 전에
        String passwordHash = encode(password);
        AppUser user = lock(userId);
        user.changePasswordHash(passwordHash);
        user.invalidateRefreshTokens();
        revokeTokensAfterCommit(userId);
        log.info("비밀번호 초기화 actor={} userId={}", actorId, userId);
    }

    /**
     * Redis 토큰 정리는 DB 커밋 뒤에 (롤백되면 안 지움). 못 쓰게 막는 건 같은 트랜잭션의 refresh_version +1이라
     * 여기서 실패해도 남은 토큰은 재발급 때 버전이 달라서 거절됨
     */
    private void revokeTokensAfterCommit(UUID userId) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    refreshTokenService.revokeAll(userId);
                } catch (RuntimeException e) {
                    // 버전으로 이미 막혀 있어서 남은 키는 TTL로 사라짐
                    log.warn("refresh token 정리 실패 userId={}. 버전이 바뀌어 재발급은 안 됨", userId, e);
                }
            }
        });
    }

    private AppUser lock(UUID userId) {
        return appUserRepository.lockById(userId).orElseThrow(() -> new ApiException(ErrorStatus.ACCOUNT_NOT_FOUND));
    }

    private String encode(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new ApiException(ErrorStatus.BAD_REQUEST);
        }
        return passwordEncoder.encode(password);
    }
}
