package com.nutalig.controller.transport.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class SelectTransportQuoteRequest {
    @NotNull
    private Long quoteId;
}
