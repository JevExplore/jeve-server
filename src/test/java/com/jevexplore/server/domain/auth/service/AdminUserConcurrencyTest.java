package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.dto.RefreshTokenOwner;
import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 트랜잭션 두 개가 실제로 겹치는 경우 (#47). 클래스에 @Transactional이 없어서 데이터가 실제로 커밋됨.
 * 다른 활성 ADMIN(로컬 시드 admin 등)을 잠깐 막았다가 끝나면 되돌리고, 만든 계정은 지움
 */
@SpringBootTest
class AdminUserConcurrencyTest {

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private RefreshTokenService refreshTokenService;

    private final List<UUID> reactivateAfter = new ArrayList<>();
    private AppUser adminA;
    private AppUser adminB;

    @BeforeEach
    void setUp() {
        for (AppUser other : appUserRepository.findAll()) {
            if (other.getUserRole() == UserRole.ADMIN && other.isActive()) {
                other.deactivate();
                appUserRepository.save(other);
                reactivateAfter.add(other.getUserId());
            }
        }
        adminA = appUserRepository.save(AppUser.create("acct-race-a", "x", "동시성 A", UserRole.ADMIN));
        adminB = appUserRepository.save(AppUser.create("acct-race-b", "x", "동시성 B", UserRole.ADMIN));
    }

    @AfterEach
    void tearDown() {
        appUserRepository.deleteAllById(List.of(adminA.getUserId(), adminB.getUserId()));
        for (UUID id : reactivateAfter) {
            appUserRepository.findById(id).ifPresent(user -> {
                user.activate();
                appUserRepository.save(user);
            });
        }
    }

    @Test
    void 두_관리자가_서로를_동시에_막으면_한쪽만_되고_관리자_한_명이_남는다() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = executor.submit(() -> deactivate(start, adminA.getUserId(), adminB.getUserId()));
            Future<String> second = executor.submit(() -> deactivate(start, adminB.getUserId(), adminA.getUserId()));
            start.countDown();

            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", "ACCOUNT4092");
        } finally {
            executor.shutdownNow();
        }
        long activeAdmins = appUserRepository.findAll().stream()
                .filter(u -> u.getUserRole() == UserRole.ADMIN && u.isActive())
                .count();
        assertThat(activeAdmins).isEqualTo(1);
    }

    @Test
    void 전부_폐기한_뒤_늦게_저장된_예전_로그인의_토큰은_재발급이_안_된다() {
        UUID userId = adminA.getUserId();
        long beforeRevoke = System.currentTimeMillis() - 1;
        refreshTokenService.revokeAll(userId);

        // 폐기 전에 시작한 로그인, 재발급이 폐기 뒤에 토큰을 저장한 경우
        String late = refreshTokenService.issue(userId, true, beforeRevoke);
        assertThat(refreshTokenService.consume(late)).isEmpty();

        // 폐기 뒤에 새로 로그인한 토큰은 그대로 됨
        String fresh = refreshTokenService.issue(userId, true, System.currentTimeMillis() + 1);
        assertThat(refreshTokenService.consume(fresh)).map(RefreshTokenOwner::userId).contains(userId);
    }

    private String deactivate(CountDownLatch start, UUID actorId, UUID targetId) throws InterruptedException {
        start.await();
        try {
            adminUserService.changeActive(actorId, targetId, false);
            return "OK";
        } catch (ApiException e) {
            return e.getErrorStatus().getCode();
        }
    }
}
