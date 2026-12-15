package com.nutalig.controller.transport.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CreateTransportQuoteRequestBookingRequest {
    @NotNull
    private Long quoteId;
    @NotBlank
    private String idempotencyKey;
    private String requestPayload;
}
