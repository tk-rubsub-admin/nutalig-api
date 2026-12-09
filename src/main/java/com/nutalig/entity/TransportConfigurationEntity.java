package com.nutalig.entity;

import com.nutalig.constant.TransportProvider;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.ZonedDateTime;

@Getter @Setter @Entity
@Table(name = "transport_configuration", uniqueConstraints = @UniqueConstraint(
        name = "uk_transport_configuration_scope",
        columnNames = {"provider", "account_code"}))
public class TransportConfigurationEntity extends AuditDateEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30)
    private TransportProvider provider;
    @Column(name = "account_code", nullable = false, length = 100)
    private String accountCode;
    @Column(nullable = false)
    private Boolean enabled = false;
    @Column(name = "base_url", nullable = false, length = 500)
    private String baseUrl;
    @Column(length = 20)
    private String market;
    @Column(name = "encrypted_api_key", columnDefinition = "LONGTEXT")
    private String encryptedApiKey;
    @Column(name = "encrypted_api_secret", columnDefinition = "LONGTEXT")
    private String encryptedApiSecret;
    @Column(name = "encrypted_webhook_secret", columnDefinition = "LONGTEXT")
    private String encryptedWebhookSecret;
    @Column(name = "settings_json", columnDefinition = "LONGTEXT")
    private String settingsJson;
    @Column(name = "encryption_version", nullable = false, length = 20)
    private String encryptionVersion = "v1";
    @Column(name = "last_tested_at")
    private ZonedDateTime lastTestedAt;
    @Column(name = "last_test_status", length = 30)
    private String lastTestStatus;
    @Column(name = "last_test_error", length = 1000)
    private String lastTestError;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "updated_by", length = 100)
    private String updatedBy;
}
