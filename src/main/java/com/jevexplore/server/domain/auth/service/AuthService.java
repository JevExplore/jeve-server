package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.LoginRequest;
import com.jevexplore.server.domain.auth.dto.LoginResponse;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

@Service
public class AuthService {

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    /** 없는 아이디일 때도 BCrypt 비교를 한 번 돌리려고 쓰는 해시. 응답 시간으로 아이디 존재 여부가 드러나지 않게 함 */
    private final String dummyPasswordHash;

    public AuthService(AppUserRepository appUserRepository, PasswordEncoder passwordEncoder, JwtProvider jwtProvider) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtProvider = jwtProvider;
        this.dummyPasswordHash = passwordEncoder.encode("dummy-password-for-timing");
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        Optional<AppUser> found = appUserRepository.findByLoginId(request.loginId().trim());

        // 아이디 유무, 활성 여부와 상관없이 비밀번호 비교는 항상 한 번 함
        boolean passwordMatches = passwordEncoder.matches(
                request.password(), found.map(AppUser::getPasswordHash).orElse(dummyPasswordHash));

        // 아이디 없음 / 비밀번호 틀림 / 비활성 계정 모두 같은 401 (어느 쪽이 틀렸는지 알려주지 않음)
        AppUser user = found
                .filter(u -> passwordMatches && u.isActive())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."));

        return new LoginResponse(
                jwtProvider.createAccessToken(user.getUserId(), user.getUserRole().name()),
                jwtProvider.accessTokenValiditySeconds(),
                user.getUserRole(),
                user.getDisplayName()
        );
    }
}
