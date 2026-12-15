package com.nutalig.repository;

import com.nutalig.entity.TemporaryUserCredentialEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TemporaryUserCredentialRepository extends JpaRepository<TemporaryUserCredentialEntity, Long> {
    Optional<TemporaryUserCredentialEntity> findByUsernameIgnoreCase(String username);

    Optional<TemporaryUserCredentialEntity> findFirstByUser_IdAndEnabledTrueAndRevokedAtIsNullOrderByExpiresAtDesc(
            String userId);
}
