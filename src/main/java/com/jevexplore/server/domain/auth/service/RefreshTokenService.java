package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.RefreshTokenOwner;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.domain.auth.repository.RefreshTokenRepository;
import com.jevexplore.server.global.security.JwtProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** refresh token은 JWT가 아니라 랜덤 문자열. 서버(Redis)에 있어야만 유효해서 로그아웃 때 바로 무효화됨 */
@Slf4j
@Service
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();
    /**
     * 교체 직후 같은 토큰이 다시 와도 이 시간 안이면 401만 주고 전체 폐기는 안 함.
     * 서버는 교체했는데 응답이 유실돼서(5xx, 네트워크 끊김, 탭 동시 호출) 프론트가 다시 부르는 경우
     */
    private static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    private final RefreshTokenRepository refreshTokenRepository;
    private final AppUserRepository appUserRepository;
    private final JwtProperties jwtProperties;
    /** 꺼져 있으면 재사용 감지 때 예전처럼 Redis 토큰을 전부 지움 (롤링 배포 중 예전 Pod도 같이 막히게) */
    private final boolean versionRevocationEnabled;

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository, AppUserRepository appUserRepository,
                               JwtProperties jwtProperties,
                               @Value("${app.auth.refresh-version-enabled:false}") boolean versionRevocationEnabled) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.appUserRepository = appUserRepository;
        this.jwtProperties = jwtProperties;
        this.versionRevocationEnabled = versionRevocationEnabled;
    }

    /** refreshVersion: 로그인은 비밀번호를 확인한 계정 행의 값, 재발급은 쓴 토큰 값 그대로 */
    public String issue(UUID userId, boolean remember, long refreshVersion) {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        refreshTokenRepository.save(hash(token), userId, remember, refreshVersion,
                jwtProperties.refreshTokenValidity());
        return token;
    }

    /**
     * 토큰을 한 번 쓰고 폐기함 (재발급마다 교체). 유효하면 그 계정 userId.
     * 이미 교체돼서 폐기된 토큰이 다시 오면 탈취로 보고 그 계정의 refresh token을 전부 폐기함 (REUSE_GRACE 이후만)
     */
    public Optional<RefreshTokenOwner> consume(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String tokenHash = hash(token);
        Optional<RefreshTokenOwner> owner = refreshTokenRepository.getAndDelete(tokenHash);
        if (owner.isPresent()) {
            refreshTokenRepository.markUsed(tokenHash, owner.get().userId(), owner.get().refreshVersion(),
                    jwtProperties.refreshTokenValidity(), REUSE_GRACE);
            return owner;
        }
        refreshTokenRepository.findUsedTokenOwner(tokenHash)
                .filter(usedOwner -> !refreshTokenRepository.isInGracePeriod(tokenHash))
                .ifPresent(usedOwner -> revokeIfCurrentVersion(tokenHash, usedOwner));
        return Optional.empty();
    }

    /**
     * 재사용된 토큰이 지금 버전 것일 때만 그 계정 refresh_version을 +1 해서 토큰을 전부 못 쓰게 함.
     * 비교와 증가를 UPDATE 한 번에 해서, 그사이 비밀번호 초기화 뒤 새로 로그인한 세션은 안 건드림.
     * 막기·초기화 전 토큰(지난 버전)은 어차피 못 쓰니 아무것도 안 함. Redis 키는 TTL로 사라짐
     */
    private void revokeIfCurrentVersion(String tokenHash, UUID userId) {
        if (!versionRevocationEnabled) {
            log.warn("이미 교체된 refresh token 재사용. 계정 토큰 전부 폐기 userId={}", userId);
            refreshTokenRepository.deleteAllByUserId(userId);
            return;
        }
        long usedVersion = refreshTokenRepository.findUsedTokenVersion(tokenHash);
        if (appUserRepository.invalidateRefreshTokensIfVersion(userId, usedVersion) == 1) {
            log.warn("이미 교체된 refresh token 재사용. 계정 토큰 전부 폐기 userId={}", userId);
        }
    }

    /** 로그아웃. 이미 없는 토큰이어도 그냥 넘어감 */
    public void revoke(String token) {
        if (token != null && !token.isBlank()) {
            refreshTokenRepository.getAndDelete(hash(token));
        }
    }

    private String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // SHA-256은 JDK에 항상 있음
        }
    }
}
