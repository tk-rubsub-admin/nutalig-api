package com.nutalig.controller.transport.request;

import com.nutalig.constant.TransportProvider;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CreateTransportConfigurationRequest {
    @NotNull private TransportProvider provider;
    @NotBlank private String accountCode;
    private Boolean enabled = false;
    @NotBlank private String baseUrl;
    private String market;
    private String settingsJson;
    private String apiKey;
    private String apiSecret;
    private String webhookSecret;
}
