package com.nutalig.controller.transport.request;

import com.nutalig.constant.TransportProvider;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class RequestTransportQuoteRequest {
    @NotNull
    private TransportProvider provider;
    private String vehicleType;
    private String pickupAddress;
    private String dropoffAddress;
    private ZonedDateTime requestedPickupAt;
    private String requestPayload;
}
