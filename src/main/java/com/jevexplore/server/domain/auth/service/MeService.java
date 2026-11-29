package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.MeResponse;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import com.jevexplore.server.global.security.AccessTokenVersionPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MeService {

    private final AppUserRepository appUserRepository;
    private final AccessTokenVersionPolicy versionPolicy;

    /**
     * 토큰 검증(JwtUserAuthenticationConverter)에서 이미 봤지만, 그 직후 막기·비밀번호 초기화가 커밋됐을 수 있어서
     * 다시 읽은 계정으로 활성·토큰 버전을 한 번 더 봄. 안 맞으면 401
     */
    @Transactional(readOnly = true)
    public MeResponse get(UUID userId, Jwt jwt) {
        return appUserRepository.findById(userId)
                .filter(AppUser::isActive)
                .filter(user -> versionPolicy.matches(jwt, user.getRefreshVersion()))
                .map(MeResponse::from)
                .orElseThrow(() -> new ApiException(ErrorStatus.UNAUTHENTICATED));
    }
}
