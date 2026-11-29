package com.nutalig.controller.purchaseorder.request;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
public class CompletePurchaseOrderProductionRequest {
    private String note;
    private PurchaseOrderDelivery delivery;

    @Data
    public static class PurchaseOrderDelivery {
        private Long deliveryId;
        private LocalDate shippedDate;
        private LocalDate expectedWarehouseDate;
        private LocalDate receivedDate;
        private Long supplierShippingId;
        private String shippingMethod;
        private Long shippingLocationId;
        private Long supplierShippingRouteId;
        private List<Detail> details;
        private List<ScrapBox> scrapBoxes;
    }

    @Data
    public static class ScrapBox {
        private BigDecimal netWeightKg;
        private BigDecimal grossWeightKg;
        private BigDecimal lengthCm;
        private BigDecimal widthCm;
        private BigDecimal heightCm;
        private BigDecimal cbmM3;
    }

    @Data
    public static class Detail {
        private Integer scrapBoxIndex;
        private Long purchaseOrderDetailId;
        private Long purchaseOrderDetailComponentId;
        private BigDecimal quantity;
        private BigDecimal cartonCount;
        private BigDecimal piecesPerCarton;
        private BigDecimal netWeightKg;
        private BigDecimal grossWeightKg;
        private BigDecimal lengthCm;
        private BigDecimal widthCm;
        private BigDecimal heightCm;
        private BigDecimal cbmM3;
        private Integer sortOrder;
    }
}
