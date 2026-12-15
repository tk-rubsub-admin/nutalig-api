package com.nutalig.dto;

import com.nutalig.constant.TransportQuoteRequestStatus;
import com.nutalig.constant.TransportQuoteSourceType;
import lombok.Data;

import java.time.ZonedDateTime;
import java.util.List;

@Data
public class TransportQuoteRequestDto {
    private Long id;
    private String requestNo;
    private TransportQuoteSourceType sourceType;
    private String purchaseOrderNo;
    private Long deliveryId;
    private TransportQuoteRequestStatus status;
    private String pickupAddressJson;
    private String dropoffAddressJson;
    private String packageJson;
    private ZonedDateTime requestedPickupAt;
    private Long selectedQuoteId;
    private ZonedDateTime expiresAt;
    private List<TransportQuoteDto> quotes;
}
