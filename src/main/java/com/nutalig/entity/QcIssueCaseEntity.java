package com.nutalig.entity;

import com.nutalig.constant.QcClaimStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;

@Getter @Setter @Entity
@Table(name = "qc_issue_case")
public class QcIssueCaseEntity extends AuditDateEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "inspection_item_id", nullable = false) private QcInspectionItemEntity inspectionItem;
    @Column(name = "issue_type", length = 100) private String issueType;
    @Column(length = 2000) private String cause;
    @Column(name = "claim_required", nullable = false) private Boolean claimRequired = false;
    @Column(name = "claim_quantity", precision = 18, scale = 5) private BigDecimal claimQuantity;
    @Column(name = "unit_price_snapshot", precision = 18, scale = 4) private BigDecimal unitPriceSnapshot;
    @Column(name = "damage_amount", precision = 18, scale = 4) private BigDecimal damageAmount;
    @Column(length = 2000) private String resolution;
    @Enumerated(EnumType.STRING) @Column(name = "claim_status", nullable = false, length = 30) private QcClaimStatus claimStatus = QcClaimStatus.NOT_REQUIRED;
    @Column(name = "supplier_notified_date") private LocalDate supplierNotifiedDate;
    @Column(name = "supplier_response", length = 2000) private String supplierResponse;
    @Column(name = "closed_date") private LocalDate closedDate;
    @Column(length = 1000) private String remark;
}
