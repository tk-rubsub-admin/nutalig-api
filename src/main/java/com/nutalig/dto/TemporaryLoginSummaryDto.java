package com.nutalig.dto;

import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class TemporaryLoginSummaryDto {
    private String username;
    private ZonedDateTime expiresAt;
}
