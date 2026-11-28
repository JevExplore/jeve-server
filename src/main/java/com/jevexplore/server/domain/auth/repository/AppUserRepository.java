package com.jevexplore.server.domain.auth.repository;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByLoginId(String loginId);

    boolean existsByUserRoleAndActiveTrue(UserRole userRole);

    List<AppUser> findAllByOrderByCreatedAtAsc();

    /**
     * 활성 계정을 그 역할로 잠그고 가져옴 (SELECT ... FOR UPDATE). 관리자 두 명이 서로를 동시에 막아서
     * 활성 ADMIN이 0명이 되는 걸 막으려고, 마지막 관리자 확인 전에 씀
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AppUser u WHERE u.userRole = :role AND u.active = true ORDER BY u.userId")
    List<AppUser> lockActiveByRole(@Param("role") UserRole role);

    /**
     * refresh_version이 아직 usedVersion이면 +1 (조건 비교와 증가를 UPDATE 한 번에). 바뀐 행 수를 돌려줌.
     * 탈취 의심(재사용) 때 씀. 그사이 비밀번호 초기화로 버전이 이미 올라갔으면 0이라 초기화 뒤 세션은 그대로
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE AppUser u
               SET u.refreshVersion = u.refreshVersion + 1, u.updatedAt = CURRENT_TIMESTAMP
             WHERE u.userId = :userId AND u.refreshVersion = :usedVersion
            """)
    int invalidateRefreshTokensIfVersion(@Param("userId") UUID userId, @Param("usedVersion") long usedVersion);

    /** 그 계정 행을 잠그고 가져옴. 막기와 비밀번호 초기화가 겹쳐도 한쪽이 다른 쪽 변경을 덮어쓰지 않게 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM AppUser u WHERE u.userId = :userId")
    Optional<AppUser> lockById(@Param("userId") UUID userId);

    /** 같은 login_id가 이미 있으면 아무것도 안 하고 0을 돌려줌. 초기 관리자 생성(#29)에서만 씀 */
    @Modifying
    @Query(value = """
            INSERT INTO auth.app_user (login_id, password_hash, display_name, user_role)
            VALUES (:loginId, :passwordHash, :displayName, 'ADMIN')
            ON CONFLICT (login_id) DO NOTHING
            """, nativeQuery = true)
    int insertAdminIfLoginIdAbsent(@Param("loginId") String loginId,
                                   @Param("passwordHash") String passwordHash,
                                   @Param("displayName") String displayName);
}
