package com.nutalig.controller.user.request;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class CreateTemporaryCredentialRequest {
    @NotBlank private String userId;
    @NotBlank private String username;
    @NotBlank private String password;
    @NotNull @Future private ZonedDateTime expiresAt;
}
