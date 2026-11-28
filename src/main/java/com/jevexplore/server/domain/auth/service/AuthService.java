package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.LoginRequest;
import com.jevexplore.server.domain.auth.dto.LoginResponse;
import com.jevexplore.server.domain.auth.dto.LoginResult;
import com.jevexplore.server.domain.auth.dto.RefreshTokenOwner;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import com.jevexplore.server.global.security.JwtProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

@Service
public class AuthService {

    /** BCrypt는 72바이트까지만 씀. 지금 버전(7.1.2) matches는 넘으면 false지만 버전에 따라 예외를 던지기도 해서 직접 막음 */
    private static final int BCRYPT_MAX_BYTES = 72;

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final RefreshTokenService refreshTokenService;
    private final LoginAttemptLimiter loginAttemptLimiter;
    /**
     * '로그인 상태 유지' 안 하면 세션 쿠키로 줄지. 꺼져 있으면 remember=false여도 예전처럼 14일 쿠키.
     * 세션 토큰을 읽고 폐기하는 코드가 모든 Pod에 배포된 뒤에 켬. 먼저 켜면 롤링 배포 중 예전 Pod가 세션 토큰을 못 지움
     */
    private final boolean sessionRefreshCookieEnabled;
    /** 없는 아이디일 때도 BCrypt 비교를 한 번 돌리려고 쓰는 해시. 응답 시간으로 아이디 존재 여부가 드러나지 않게 함 */
    private final String dummyPasswordHash;

    public AuthService(AppUserRepository appUserRepository, PasswordEncoder passwordEncoder, JwtProvider jwtProvider,
                       RefreshTokenService refreshTokenService, LoginAttemptLimiter loginAttemptLimiter,
                       @Value("${app.auth.session-refresh-cookie:true}") boolean sessionRefreshCookieEnabled) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.refreshTokenService = refreshTokenService;
        this.loginAttemptLimiter = loginAttemptLimiter;
        this.sessionRefreshCookieEnabled = sessionRefreshCookieEnabled;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    // @Transactional 안 붙임. 조회는 repository 기본 트랜잭션에서 끝나고, BCrypt 비교 동안 DB 커넥션을 잡고 있지 않게 함
    public LoginResult login(LoginRequest request, String clientIp) {
        String loginId = request.loginId().trim();
        // 비밀번호 비교 전에 시도 한 번을 씀. 다 썼으면 여기서 429
        loginAttemptLimiter.acquire(loginId, clientIp);
        Optional<AppUser> found = appUserRepository.findByLoginId(loginId);

        // 72바이트 넘는 비밀번호는 저장될 수 없으니 무조건 실패. 비교는 빈 값으로 한 번 돌려서 시간만 맞춤
        boolean tooLong = request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
        String rawPassword = tooLong ? "" : request.password();

        // 아이디 유무, 활성 여부와 상관없이 비밀번호 비교는 항상 한 번 함
        boolean passwordMatches = passwordEncoder.matches(
                rawPassword, found.map(AppUser::getPasswordHash).orElse(dummyPasswordHash)) && !tooLong;

        // 아이디 없음 / 비밀번호 틀림 / 비활성 계정 모두 같은 401 (어느 쪽이 틀렸는지 알려주지 않음)
        AppUser user = found
                .filter(u -> passwordMatches && u.isActive())
                .orElseThrow(() -> new ApiException(ErrorStatus.LOGIN_FAILED));

        loginAttemptLimiter.reset(loginId, clientIp);
        // 비밀번호를 확인한 그 행의 버전. 확인 뒤 관리자가 초기화했으면 버전이 달라서 이 토큰은 재발급 때 거절됨
        return issueTokens(user, request.rememberOrDefault() || !sessionRefreshCookieEnabled,
                user.getRefreshVersion());
    }

    /** refresh token은 한 번 쓰면 폐기되고 새로 발급됨. 그 사이 비활성화된 계정이면 401 */
    public LoginResult refresh(String refreshToken) {
        RefreshTokenOwner owner = refreshTokenService.consume(refreshToken)
                .orElseThrow(() -> new ApiException(ErrorStatus.REFRESH_TOKEN_INVALID));
        // 막혔거나, 토큰을 받은 뒤 막기·비밀번호 초기화가 있었으면(버전이 다름) 거절
        AppUser user = appUserRepository.findById(owner.userId())
                .filter(AppUser::isActive)
                .filter(found -> found.getRefreshVersion() == owner.refreshVersion())
                .orElseThrow(() -> new ApiException(ErrorStatus.REFRESH_TOKEN_INVALID));

        // 처음 로그인 때 고른 '로그인 상태 유지'를 그대로 이어감
        return issueTokens(user, owner.remember(), owner.refreshVersion());
    }

    public void logout(String refreshToken) {
        refreshTokenService.revoke(refreshToken);
    }

    private LoginResult issueTokens(AppUser user, boolean remember, long refreshVersion) {
        LoginResponse response = new LoginResponse(
                jwtProvider.createAccessToken(user.getUserId(), user.getUserRole().name(), refreshVersion),
                jwtProvider.accessTokenValiditySeconds(),
                user.getUserRole(),
                user.getDisplayName()
        );
        return new LoginResult(response, refreshTokenService.issue(user.getUserId(), remember, refreshVersion), remember);
    }
}
