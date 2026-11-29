package com.jevexplore.server.domain.auth.service;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import com.jevexplore.server.domain.auth.repository.AppUserRepository;
import com.jevexplore.server.global.exception.ApiException;
import com.jevexplore.server.global.exception.ErrorStatus;
import com.jevexplore.server.global.security.JwtProvider;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 토큰 검증을 통과한 뒤 계정이 바뀐 경우 (#79). 필터를 거치지 않고 서비스에 바로 넣어서 다시 읽는 검사만 봄 */
// 실행 환경에서 버전 검사를 꺼도 이 테스트는 켠 상태로
@SpringBootTest(properties = "app.auth.access-version-check-enabled=true")
@Transactional
class MeServiceTest {

    @Autowired
    private MeService meService;

    @Autowired
    private AppUserRepository appUserRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void 다시_읽은_계정이_그대로면_내_정보를_준다() {
        AppUser user = save("me-service-ok");
        assertThat(meService.get(user.getUserId(), jwt(user.getRefreshVersion())).loginId()).isEqualTo("me-service-ok");
    }

    @Test
    void 그사이_막혔으면_401() {
        AppUser user = save("me-service-blocked");
        Jwt jwt = jwt(user.getRefreshVersion());
        user.deactivate();
        appUserRepository.saveAndFlush(user);
        // 서비스가 같은 트랜잭션의 엔티티가 아니라 DB 값을 읽게
        entityManager.clear();
        assertUnauthenticated(user, jwt);
    }

    @Test
    void 그사이_토큰_버전이_올랐으면_401() {
        AppUser user = save("me-service-version");
        Jwt jwt = jwt(user.getRefreshVersion());
        user.invalidateRefreshTokens();
        appUserRepository.saveAndFlush(user);
        // 서비스가 같은 트랜잭션의 엔티티가 아니라 DB 값을 읽게
        entityManager.clear();
        assertUnauthenticated(user, jwt);
    }

    private AppUser save(String loginId) {
        return appUserRepository.saveAndFlush(AppUser.create(loginId, "hash", "테스트", UserRole.USER));
    }

    private void assertUnauthenticated(AppUser user, Jwt jwt) {
        assertThatThrownBy(() -> meService.get(user.getUserId(), jwt))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorStatus()).isEqualTo(ErrorStatus.UNAUTHENTICATED));
    }

    private static Jwt jwt(long version) {
        return Jwt.withTokenValue("test-token").header("alg", "HS256").subject("me")
                .claim(JwtProvider.VERSION_CLAIM, version).build();
    }
}
