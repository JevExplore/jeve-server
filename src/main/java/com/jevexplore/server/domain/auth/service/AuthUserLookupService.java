package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.security.TokenUserLookup;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

/** 요청마다 토큰 사용자의 활성 여부, 현재 역할을 조회 (PK 조회 한 번) */
@Service
@RequiredArgsConstructor
public class AuthUserLookupService implements TokenUserLookup {

    private final AppUserRepository appUserRepository;

    @Override
    public Optional<String> findActiveUserRole(UUID userId) {
        return appUserRepository.findById(userId)
                .filter(AppUser::isActive)
                .map(user -> user.getUserRole().name());
    }
}
