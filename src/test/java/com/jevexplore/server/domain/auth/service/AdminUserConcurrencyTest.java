package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 트랜잭션이 실제로 커밋, 겹치는 경우 (#47). 클래스에 @Transactional이 없어서 데이터가 실제로 커밋됨.
 * 마지막 관리자 테스트는 활성 ADMIN이 둘뿐이어야 해서 다른 활성 ADMIN(로컬 시드 admin 등)을 잠깐 막았다가 되돌림.
 * 테스트가 도중에 죽어서 시드 admin이 막힌 채 남으면 R__local_test_users.sql을 다시 돌리면 됨 (is_active = true로 덮어씀)
 */
@SpringBootTest(properties = "app.auth.refresh-version-enabled=true")
class AdminUserConcurrencyTest {

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private AuthService authService;

    @Autowired
    private org.springframework.data.redis.core.StringRedisTemplate redisTemplate;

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
    void 버전이_안_바뀐_계정은_버전_없는_예전_토큰도_재발급된다() {
        // #47 전에 저장된 토큰: 주인 키만 있고 버전 키 없음 (→ 0). 관리자가 손댄 적 없는 계정(0)
        String old = UUID.randomUUID().toString();
        redisTemplate.opsForValue().set("auth:refresh:" + sha256(old), adminA.getUserId().toString(),
                java.time.Duration.ofMinutes(1));
        assertThat(redisTemplate.hasKey("auth:refresh-version:" + sha256(old))).isFalse();
        assertThat(authService.refresh(old).refreshToken()).isNotBlank();
    }

    @Test
    void 비밀번호를_초기화하면_전에_받은_토큰과_늦게_저장된_예전_버전_토큰이_막힌다() {
        UUID userId = adminB.getUserId();
        String before = refreshTokenService.issue(userId, true, 0);

        adminUserService.resetPassword(adminA.getUserId(), userId, "reset-password-12");
        assertThat(appUserRepository.findById(userId).orElseThrow().getRefreshVersion()).isEqualTo(1);

        // 초기화 전에 받은 토큰 (Redis 정리가 실패했다고 쳐도 버전이 달라서 막힘)
        assertRefreshRejected(before);
        // 초기화와 동시에 진행 중이던 로그인이 예전 행(버전 0)을 읽고 초기화 뒤에 저장한 토큰
        assertRefreshRejected(refreshTokenService.issue(userId, true, 0));
        // 초기화 뒤 새로 로그인한 토큰은 됨
        assertThat(authService.refresh(refreshTokenService.issue(userId, true, 1)).refreshToken()).isNotBlank();
    }

    @Test
    void 초기화_전_토큰을_유예_뒤에_다시_써도_초기화_뒤_세션은_안_끊긴다() {
        UUID userId = adminB.getUserId();
        String before = refreshTokenService.issue(userId, true, 0);
        adminUserService.resetPassword(adminA.getUserId(), userId, "reset-password-12");
        assertRefreshRejected(before);
        String after = refreshTokenService.issue(userId, true, 1);

        // 유예(10초) 지난 것처럼 grace 키를 지우고 예전 토큰을 다시 씀 → 지난 버전이라 전체 폐기 안 함
        redisTemplate.delete("auth:refresh-grace:" + sha256(before));
        assertRefreshRejected(before);
        assertThat(authService.refresh(after).refreshToken()).isNotBlank();
    }

    @Test
    void 지금_버전_토큰을_유예_뒤에_다시_쓰면_전부_폐기된다() {
        UUID userId = adminB.getUserId();
        String first = refreshTokenService.issue(userId, true, 0);
        String second = authService.refresh(first).refreshToken();
        redisTemplate.delete("auth:refresh-grace:" + sha256(first));
        assertRefreshRejected(first);
        assertThat(appUserRepository.findById(userId).orElseThrow().getRefreshVersion()).isEqualTo(1);
        assertRefreshRejected(second);
    }

    @Test
    void 재사용_처리_전에_초기화로_버전이_올랐으면_버전을_또_안_올린다() {
        // 재사용 감지가 버전을 읽은 뒤 초기화가 먼저 커밋된 경우: 조건부 UPDATE가 0건이라 초기화 뒤 세션은 그대로
        UUID userId = adminB.getUserId();
        adminUserService.resetPassword(adminA.getUserId(), userId, "reset-password-12");
        assertThat(appUserRepository.invalidateRefreshTokensIfVersion(userId, 0)).isZero();
        assertThat(appUserRepository.findById(userId).orElseThrow().getRefreshVersion()).isEqualTo(1);
    }

    @Test
    void 막았다_다시_열어도_막기_전에_받은_토큰은_안_된다() {
        UUID userId = adminB.getUserId();
        String before = refreshTokenService.issue(userId, true, 0);
        adminUserService.changeActive(adminA.getUserId(), userId, false);
        adminUserService.changeActive(adminA.getUserId(), userId, true);
        assertRefreshRejected(before);
    }

    @Test
    void 버전_증가는_트랜잭션과_같이_롤백된다() {
        UUID userId = adminB.getUserId();
        transactionTemplate.executeWithoutResult(status -> {
            adminUserService.resetPassword(adminA.getUserId(), userId, "reset-password-12");
            status.setRollbackOnly();
        });
        assertThat(appUserRepository.findById(userId).orElseThrow().getRefreshVersion()).isZero();
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void assertRefreshRejected(String token) {
        assertThatThrownBy(() -> authService.refresh(token))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorStatus()).isEqualTo(ErrorStatus.REFRESH_TOKEN_INVALID));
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
