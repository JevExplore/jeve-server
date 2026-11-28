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
 * 트랜잭션이 실제로 커밋, 겹치는 경우 (#47). 클래스에 @Transactional이 없어서 데이터가 실제로 커밋됨.
 * 마지막 관리자 테스트는 활성 ADMIN이 둘뿐이어야 해서 다른 활성 ADMIN(로컬 시드 admin 등)을 잠깐 막았다가 되돌림.
 * 테스트가 도중에 죽어서 시드 admin이 막힌 채 남으면 R__local_test_users.sql을 다시 돌리면 됨 (is_active = true로 덮어씀)
 */
@SpringBootTest
class AdminUserConcurrencyTest {

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private com.jevexplore.server.domain.auth.repository.RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    private final List<UUID> reactivateAfter = new ArrayList<>();
    private AppUser adminA;
    private AppUser adminB;

    @BeforeEach
    void setUp() {
        // 실행마다 다른 아이디. 앞 실행이 정리 못 하고 죽어도 충돌 안 남
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        adminA = appUserRepository.save(AppUser.create("acct-race-a-" + suffix, "x", "동시성 A", UserRole.ADMIN));
        adminB = appUserRepository.save(AppUser.create("acct-race-b-" + suffix, "x", "동시성 B", UserRole.ADMIN));
    }

    @AfterEach
    void tearDown() {
        // 준비 중 실패해도 되돌리기는 꼭 함
        try {
            List<UUID> created = new ArrayList<>();
            if (adminA != null) {
                created.add(adminA.getUserId());
            }
            if (adminB != null) {
                created.add(adminB.getUserId());
            }
            appUserRepository.deleteAllById(created);
        } finally {
            reactivateOthers();
        }
    }

    private void deactivateOtherAdmins() {
        for (AppUser other : appUserRepository.findAll()) {
            boolean mine = other.getUserId().equals(adminA.getUserId()) || other.getUserId().equals(adminB.getUserId());
            if (!mine && other.getUserRole() == UserRole.ADMIN && other.isActive()) {
                reactivateAfter.add(other.getUserId());
                other.deactivate();
                appUserRepository.save(other);
            }
        }
    }

    private void reactivateOthers() {
        for (UUID id : reactivateAfter) {
            appUserRepository.findById(id).ifPresent(user -> {
                user.activate();
                appUserRepository.save(user);
            });
        }
    }

    @Test
    void 두_관리자가_서로를_동시에_막으면_한쪽만_되고_관리자_한_명이_남는다() throws Exception {
        deactivateOtherAdmins();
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

    @Test
    void 폐기_기록이_없으면_예전_토큰도_재발급된다() {
        // #47 전에 저장된 토큰(로그인 시각 0), 관리자가 손댄 적 없는 계정
        String old = refreshTokenService.issue(adminA.getUserId(), true, 0);
        assertThat(refreshTokenService.consume(old)).map(RefreshTokenOwner::userId).contains(adminA.getUserId());
    }

    @Test
    void 비밀번호_초기화의_토큰_폐기는_커밋_뒤에_한다() {
        UUID userId = adminB.getUserId();
        transactionTemplate.executeWithoutResult(status -> {
            adminUserService.resetPassword(adminA.getUserId(), userId, "reset-password-12");
            // 아직 커밋 전: 폐기 시각이 없어야 함 (있으면 그 사이 예전 비밀번호로 한 로그인이 살아남음)
            assertThat(refreshTokenRepository.revokedAt(userId)).isZero();
        });
        assertThat(refreshTokenRepository.revokedAt(userId)).isPositive();
    }

    @Test
    void 비밀번호를_초기화하면_전에_받은_refresh_token이_막힌다() {
        UUID userId = adminB.getUserId();
        String before = refreshTokenService.issue(userId, true, System.currentTimeMillis() - 1);
        adminUserService.resetPassword(adminA.getUserId(), userId, "reset-password-12");
        assertThat(refreshTokenService.consume(before)).isEmpty();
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
