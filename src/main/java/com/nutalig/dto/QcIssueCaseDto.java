package com.nutalig.dto;
import com.nutalig.constant.QcClaimStatus;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
@Data
public class QcIssueCaseDto {
    private Long id; private Long inspectionItemId; private String issueType; private String cause;
    private Boolean claimRequired; private BigDecimal claimQuantity; private BigDecimal unitPriceSnapshot;
    private BigDecimal damageAmount; private String resolution; private QcClaimStatus claimStatus;
    private LocalDate supplierNotifiedDate; private String supplierResponse; private LocalDate closedDate; private String remark;
}
