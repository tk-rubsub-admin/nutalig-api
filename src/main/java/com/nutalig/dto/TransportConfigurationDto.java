package com.nutalig.dto;

import com.nutalig.constant.TransportProvider;
import lombok.Data;
import java.time.ZonedDateTime;

@Data
public class TransportConfigurationDto {
    private Long id;
    private TransportProvider provider;
    private String accountCode;
    private Boolean enabled;
    private String baseUrl;
    private String market;
    private String settingsJson;
    private boolean apiKeyConfigured;
    private boolean apiSecretConfigured;
    private boolean webhookSecretConfigured;
    private ZonedDateTime lastTestedAt;
    private String lastTestStatus;
    private String lastTestError;
    private String createdBy;
    private String updatedBy;
    private ZonedDateTime updatedDate;
}
