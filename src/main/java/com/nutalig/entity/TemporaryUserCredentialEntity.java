package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.ZonedDateTime;

@Getter
@Setter
@Entity
@Table(name = "temporary_user_credential", uniqueConstraints = @UniqueConstraint(
        name = "uk_temporary_user_credential_username", columnNames = "username"))
public class TemporaryUserCredentialEntity extends AuditDateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String username;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @Column(name = "expires_at", nullable = false)
    private ZonedDateTime expiresAt;

    @Column(nullable = false)
    private Boolean enabled = true;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "last_login_at")
    private ZonedDateTime lastLoginAt;

    @Column(name = "revoked_at")
    private ZonedDateTime revokedAt;
}
