package com.nutalig.controller.purchaseorder.request;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.math.BigDecimal;
@Data
public class QcInspectionItemRequest {
    @NotNull private Long goodReceiptDetailId;
    private Long deliveryDetailId;
    private String lotNo;
    @NotNull @DecimalMin("0") private BigDecimal inspectedQuantity;
    @NotNull @DecimalMin("0") private BigDecimal passQuantity;
    @NotNull @DecimalMin("0") private BigDecimal ngQuantity;
    @NotNull @DecimalMin("0") private BigDecimal holdQuantity;
    @NotNull @DecimalMin("0") private BigDecimal lostQuantity;
    private String remark;
}
