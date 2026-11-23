package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.LoginRequest;
import com.jevexplore.server.domain.auth.dto.LoginResponse;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.JwtProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        // 아이디 없음 / 비밀번호 틀림 / 비활성 계정 모두 같은 401로 응답 (어느 쪽이 틀렸는지 알려주지 않음)
        AppUser user = appUserRepository.findByLoginId(request.loginId().trim())
                .filter(AppUser::isActive)
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다."));

        return new LoginResponse(
                jwtProvider.createAccessToken(user.getUserId(), user.getUserRole()),
                jwtProvider.accessTokenValiditySeconds(),
                user.getUserRole(),
                user.getDisplayName()
        );
    }
}
