package com.nutalig.entity;

import com.nutalig.constant.QcInspectionStatus;
import com.nutalig.constant.QcInspectionType;
import com.nutalig.constant.QcResultStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@Table(name = "qc_inspection", uniqueConstraints = @UniqueConstraint(name = "uk_qc_inspection_no", columnNames = "inspection_no"))
public class QcInspectionEntity extends AuditDateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "inspection_no", nullable = false, length = 100)
    private String inspectionNo;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "delivery_id", nullable = false)
    private PurchaseOrderDeliveryEntity delivery;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "receipt_no", referencedColumnName = "receipt_no")
    private GoodReceiptEntity receipt;
    @Column(name = "inspection_date", nullable = false)
    private LocalDate inspectionDate;
    @Column(name = "qc_lead_user_id")
    private Long qcLeadUserId;
    @Enumerated(EnumType.STRING)
    @Column(name = "inspection_type", nullable = false, length = 20)
    private QcInspectionType inspectionType = QcInspectionType.INITIAL;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reinspection_of_id")
    private QcInspectionEntity reinspectionOf;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private QcInspectionStatus status = QcInspectionStatus.DRAFT;
    @Enumerated(EnumType.STRING)
    @Column(name = "result_status", length = 30)
    private QcResultStatus resultStatus;
    @Column(length = 2000)
    private String summary;
    @Column(length = 2000)
    private String remark;
    @Column(name = "submitted_by", length = 100)
    private String submittedBy;
    @Column(name = "submitted_date")
    private ZonedDateTime submittedDate;
    @Column(name = "confirmed_by", length = 100)
    private String confirmedBy;
    @Column(name = "confirmed_date")
    private ZonedDateTime confirmedDate;
    @Column(name = "created_by", length = 100)
    private String createdBy;
    @Column(name = "updated_by", length = 100)
    private String updatedBy;
    @OneToMany(mappedBy = "inspection", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<QcInspectionItemEntity> items = new ArrayList<>();
}
