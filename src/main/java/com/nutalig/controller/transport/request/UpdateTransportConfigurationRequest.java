package com.nutalig.controller.transport.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class UpdateTransportConfigurationRequest {
    @NotBlank private String accountCode;
    private Boolean enabled;
    @NotBlank private String baseUrl;
    private String market;
    private String settingsJson;
    private String apiKey;
    private String apiSecret;
    private String webhookSecret;
    private Boolean clearApiKey = false;
    private Boolean clearApiSecret = false;
    private Boolean clearWebhookSecret = false;
}
