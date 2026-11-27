package com.nutalig.dto;

import com.nutalig.constant.PurchaseOrderDeliveryDetailReceiveStatus;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class PurchaseOrderDeliveryDetailDto {
    private Long id;
    private Long scrapBoxId;
    private Long purchaseOrderDetailId;
    private Long purchaseOrderDetailComponentId;
    private String productName;
    private String componentName;
    private BigDecimal quantity;
    private BigDecimal cartonCount;
    private BigDecimal piecesPerCarton;
    private BigDecimal receivedCartonCount;
    private BigDecimal receivedPiecesPerCarton;
    private BigDecimal receivedQuantity;
    private PurchaseOrderDeliveryDetailReceiveStatus receiveStatus;
    private java.time.ZonedDateTime warehouseReceivedAt;
    private String warehouseReceivedBy;
    private String warehouseReceivedByName;
    private BigDecimal netWeightKg;
    private BigDecimal grossWeightKg;
    private BigDecimal lengthCm;
    private BigDecimal widthCm;
    private BigDecimal heightCm;
    private BigDecimal cbmM3;
    private Integer sortOrder;
}
