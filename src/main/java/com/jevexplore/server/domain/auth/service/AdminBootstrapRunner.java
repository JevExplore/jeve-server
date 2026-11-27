package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 활성 ADMIN이 하나도 없을 때만 초기 관리자 1개를 만든다 (#29).
 * 이미 있으면 아무것도 안 함. 재시작해도 비밀번호를 덮어쓰지 않는다.
 * server 2대가 동시에 떠도 INSERT ... ON CONFLICT DO NOTHING이라 늦게 온 쪽도 실패하지 않는다
 */
@Slf4j
@Component
@EnableConfigurationProperties(AdminBootstrapProperties.class)
public class AdminBootstrapRunner implements ApplicationRunner {

    private final AdminBootstrapProperties properties;
    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(AdminBootstrapProperties properties, AppUserRepository appUserRepository,
                                PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.enabled()) {
            return;
        }
        if (appUserRepository.existsByUserRoleAndActiveTrue(UserRole.ADMIN)) {
            log.info("활성 ADMIN 계정이 있어 초기 관리자 생성을 건너뜀");
            return;
        }

        int inserted = appUserRepository.insertAdminIfLoginIdAbsent(
                properties.loginId(), passwordEncoder.encode(properties.password()), properties.displayName());
        if (inserted == 1) {
            log.info("초기 관리자 계정 생성: loginId={}", properties.loginId());
            return;
        }

        // 같은 아이디가 이미 있음. 기존 계정은 안 건드림
        appUserRepository.findByLoginId(properties.loginId()).ifPresent(existing -> {
            if (existing.getUserRole() == UserRole.ADMIN && existing.isActive()) {
                log.info("다른 파드가 초기 관리자를 먼저 만듦: loginId={}", properties.loginId());
            } else {
                log.warn("loginId={} 계정이 이미 있어(role={}, active={}) 초기 관리자를 만들지 않음. "
                                + "활성 ADMIN이 없으니 다른 아이디로 Secret을 다시 만들거나 그 계정을 활성 ADMIN으로 바꿔야 함",
                        properties.loginId(), existing.getUserRole(), existing.isActive());
            }
        });
    }
}
