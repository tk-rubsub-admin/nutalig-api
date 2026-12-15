package com.nutalig.dto;

import com.nutalig.constant.TransportDeliveryStatus;
import com.nutalig.constant.TransportProvider;
import lombok.Data;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

@Data
public class TransportBookingDto {
    private Long id;
    private Long quoteRequestId;
    private Long transportConfigurationId;
    private Long deliveryId;
    private Long quoteId;
    private TransportProvider provider;
    private String providerOrderId;
    private String providerQuoteId;
    private TransportDeliveryStatus status;
    private String vehicleType;
    private String pickupAddress;
    private String dropoffAddress;
    private String pickupContactName;
    private String pickupContactPhone;
    private String dropoffContactName;
    private String dropoffContactPhone;
    private BigDecimal quotedAmount;
    private BigDecimal finalAmount;
    private String currency;
    private ZonedDateTime estimatedPickupAt;
    private ZonedDateTime estimatedDeliveryAt;
    private String driverName;
    private String driverPhone;
    private String vehiclePlate;
    private String trackingUrl;
    private String idempotencyKey;
    private String lastErrorCode;
    private String lastErrorMessage;
    private ZonedDateTime createdDate;
    private ZonedDateTime updatedDate;
}
