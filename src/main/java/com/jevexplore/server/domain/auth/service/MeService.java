package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.MeResponse;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MeService {

    private final AppUserRepository appUserRepository;

    /** 토큰 검증(JwtUserAuthenticationConverter)에서 활성 계정인 것은 이미 확인함. 그 사이 막혔으면 401 */
    @Transactional(readOnly = true)
    public MeResponse get(UUID userId) {
        return appUserRepository.findById(userId)
                .filter(AppUser::isActive)
                .map(MeResponse::from)
                .orElseThrow(() -> new ApiException(ErrorStatus.UNAUTHENTICATED));
    }
}
