package com.nutalig.controller.transport.request;

import com.nutalig.constant.TransportQuoteSourceType;
import com.nutalig.dto.AddressTransportDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class CreateTransportQuoteRequestRequest {
    @NotNull
    private TransportQuoteSourceType sourceType;
    private String purchaseOrderNo;
    private Long deliveryId;
    @Valid
    private AddressTransportDto pickupAddress;
    @Valid
    private AddressTransportDto dropoffAddress;
    private Object deliveryPackage;
    private ZonedDateTime requestedPickupAt;
}
