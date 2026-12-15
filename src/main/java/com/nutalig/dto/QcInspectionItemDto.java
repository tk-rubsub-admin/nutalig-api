package com.nutalig.dto;
import com.nutalig.constant.QcResultStatus;
import lombok.Data;
import java.math.BigDecimal;
import java.util.List;
@Data
public class QcInspectionItemDto {
    private Long id; private Long goodReceiptDetailId; private Long deliveryDetailId; private Long purchaseOrderDetailId;
    private String productName; private String componentName; private String lotNo;
    private BigDecimal quantityReceived; private BigDecimal inspectedQuantity; private BigDecimal passQuantity;
    private BigDecimal ngQuantity; private BigDecimal holdQuantity; private BigDecimal lostQuantity;
    private BigDecimal usableQuantity; private BigDecimal defectPercentage; private BigDecimal unitPrice;
    private String currency; private BigDecimal damageAmount; private QcResultStatus qcResult;
    private String remark; private List<QcIssueCaseDto> issues;
}
