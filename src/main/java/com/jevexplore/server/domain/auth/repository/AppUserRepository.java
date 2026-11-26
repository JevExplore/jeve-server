package com.jevexplore.server.domain.auth.repository;

import com.jevexplore.server.domain.auth.entity.AppUser;
import com.jevexplore.server.domain.auth.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByLoginId(String loginId);

    boolean existsByUserRoleAndActiveTrue(UserRole userRole);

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
