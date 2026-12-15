package com.nutalig.dto;

import com.nutalig.constant.GoodReceiptStatus;
import com.nutalig.constant.PurchaseOrderDeliveryStatus;
import lombok.Data;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;

@Data
public class GoodReceiptDto {
    private String receiptNo;
    private String purchaseOrderNo;
    private Long deliveryId;
    private String deliveryNo;
    private PurchaseOrderDeliveryStatus deliveryStatus;
    private String supplierName;
    private String shippingMethod;
    private String trackingNumber;
    private String shippingRouteCode;
    private String originLocationName;
    private String destinationLocationName;
    private Long warehouseId;
    private LocalDate scheduledDeliveryDate;
    private LocalDate scheduledQcDate;
    private LocalDate receivedDate;
    private UserDto receivedBy;
    private GoodReceiptStatus status;
    private String remark;
    private ZonedDateTime createdDate;
    private List<GoodReceiptDetailDto> details;
}
