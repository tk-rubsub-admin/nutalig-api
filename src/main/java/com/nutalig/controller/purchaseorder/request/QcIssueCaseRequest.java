package com.nutalig.controller.purchaseorder.request;
import com.nutalig.constant.QcClaimStatus;
import jakarta.validation.constraints.DecimalMin;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
@Data
public class QcIssueCaseRequest {
    private String issueType;
    private String cause;
    private Boolean claimRequired;
    @DecimalMin("0") private BigDecimal claimQuantity;
    private BigDecimal unitPriceSnapshot;
    private BigDecimal damageAmount;
    private String resolution;
    private QcClaimStatus claimStatus;
    private LocalDate supplierNotifiedDate;
    private String supplierResponse;
    private LocalDate closedDate;
    private String remark;
}
