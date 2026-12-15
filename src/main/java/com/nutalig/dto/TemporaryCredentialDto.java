package com.nutalig.dto;

import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class TemporaryCredentialDto {
    private Long id;
    private String username;
    private String userId;
    private String displayName;
    private ZonedDateTime expiresAt;
    private Boolean enabled;
    private ZonedDateTime lastLoginAt;
    private ZonedDateTime revokedAt;
}
