package com.jevexplore.server.domain.auth.repository;

import com.jevexplore.server.domain.auth.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByLoginId(String loginId);
}
