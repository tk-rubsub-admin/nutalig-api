package com.nutalig.dto;

import com.nutalig.constant.TransportDeliveryStatus;
import com.nutalig.constant.TransportProvider;
import lombok.Data;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

@Data
public class TransportQuoteDto {
    private Long id;
    private Long quoteRequestId;
    private Long transportConfigurationId;
    private Long deliveryId;
    private TransportProvider provider;
    private String providerQuoteId;
    private TransportDeliveryStatus status;
    private String quoteStatus;
    private String vehicleType;
    private String pickupAddress;
    private String dropoffAddress;
    private BigDecimal quotedAmount;
    private String currency;
    private ZonedDateTime estimatedPickupAt;
    private ZonedDateTime estimatedDeliveryAt;
    private ZonedDateTime expiresAt;
    private ZonedDateTime createdDate;
    private String errorCode;
    private String errorMessage;
}
