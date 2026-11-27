package com.nutalig.controller.purchaseorder.request;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class MarkPurchaseOrderDeliveryDetailReceivedRequest {
    private String token;
    private BigDecimal receivedCartonCount;
    private BigDecimal piecesPerCarton;
}
