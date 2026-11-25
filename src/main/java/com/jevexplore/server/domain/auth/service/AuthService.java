package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.LoginRequest;
import com.jevexplore.server.domain.auth.dto.LoginResponse;
import com.jevexplore.server.domain.auth.dto.LoginResult;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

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
    /** 없는 아이디일 때도 BCrypt 비교를 한 번 돌리려고 쓰는 해시. 응답 시간으로 아이디 존재 여부가 드러나지 않게 함 */
    private final String dummyPasswordHash;

    public AuthService(AppUserRepository appUserRepository, PasswordEncoder passwordEncoder, JwtProvider jwtProvider,
                       RefreshTokenService refreshTokenService) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.refreshTokenService = refreshTokenService;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    // @Transactional 안 붙임. 조회는 repository 기본 트랜잭션에서 끝나고, BCrypt 비교 동안 DB 커넥션을 잡고 있지 않게 함
    public LoginResult login(LoginRequest request) {
        Optional<AppUser> found = appUserRepository.findByLoginId(request.loginId().trim());

        // 72바이트 넘는 비밀번호는 저장될 수 없으니 무조건 실패. 비교는 빈 값으로 한 번 돌려서 시간만 맞춤
        boolean tooLong = request.password().getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES;
        String rawPassword = tooLong ? "" : request.password();

        // 아이디 유무, 활성 여부와 상관없이 비밀번호 비교는 항상 한 번 함
        boolean passwordMatches = passwordEncoder.matches(
                rawPassword, found.map(AppUser::getPasswordHash).orElse(dummyPasswordHash)) && !tooLong;

        // 아이디 없음 / 비밀번호 틀림 / 비활성 계정 모두 같은 401 (어느 쪽이 틀렸는지 알려주지 않음)
        AppUser user = found
                .filter(u -> passwordMatches && u.isActive())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."));

        return issueTokens(user);
    }

    /** refresh token은 한 번 쓰면 폐기되고 새로 발급됨. 그 사이 비활성화된 계정이면 401 */
    public LoginResult refresh(String refreshToken) {
        AppUser user = refreshTokenService.consume(refreshToken)
                .flatMap(appUserRepository::findById)
                .filter(AppUser::isActive)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

        return issueTokens(user);
    }

    public void logout(String refreshToken) {
        refreshTokenService.revoke(refreshToken);
    }

    private LoginResult issueTokens(AppUser user) {
        LoginResponse response = new LoginResponse(
                jwtProvider.createAccessToken(user.getUserId(), user.getUserRole().name()),
                jwtProvider.accessTokenValiditySeconds(),
                user.getUserRole(),
                user.getDisplayName()
        );
        return new LoginResult(response, refreshTokenService.issue(user.getUserId()));
    }
}
