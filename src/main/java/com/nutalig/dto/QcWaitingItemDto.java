package com.nutalig.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class QcWaitingItemDto {
    private LocalDate scheduledQcDate;
    private String receiptNo;
    private String purchaseOrderNo;
    private Long deliveryId;
    private String deliveryNo;
    private Long goodReceiptDetailId;
    private Long deliveryDetailId;
    private String productName;
    private String componentName;
    private String lotNo;
    private BigDecimal receivedQuantity;
    private BigDecimal allocatedQuantity;
    private BigDecimal availableQuantity;
    private String qcStatus;
}
