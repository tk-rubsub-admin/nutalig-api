package com.nutalig.dto;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class QcAvailableItemDto {
    private Long goodReceiptDetailId;
    private Long deliveryDetailId;
    private String productName;
    private String componentName;
    private String lotNo;
    private BigDecimal receivedQuantity;
    private BigDecimal allocatedQuantity;
    private BigDecimal availableQuantity;
}
