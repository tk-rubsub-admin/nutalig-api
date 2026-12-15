package com.nutalig.entity;

import com.nutalig.constant.QcResultStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter @Setter @Entity
@Table(name = "qc_inspection_item")
public class QcInspectionItemEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "inspection_id", nullable = false) private QcInspectionEntity inspection;
    @ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "good_receipt_detail_id") private GoodReceiptDetailEntity goodReceiptDetail;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "delivery_detail_id", nullable = false) private PurchaseOrderDeliveryDetailEntity deliveryDetail;
    @Column(name = "purchase_order_detail_id") private Long purchaseOrderDetailId;
    @Column(name = "product_name_snapshot", length = 255) private String productNameSnapshot;
    @Column(name = "component_name_snapshot", length = 255) private String componentNameSnapshot;
    @Column(name = "lot_no", length = 100) private String lotNo;
    @Column(name = "quantity_received_snapshot", precision = 18, scale = 5) private BigDecimal quantityReceivedSnapshot;
    @Column(name = "inspected_quantity", nullable = false, precision = 18, scale = 5) private BigDecimal inspectedQuantity;
    @Column(name = "pass_quantity", nullable = false, precision = 18, scale = 5) private BigDecimal passQuantity;
    @Column(name = "ng_quantity", nullable = false, precision = 18, scale = 5) private BigDecimal ngQuantity;
    @Column(name = "hold_quantity", nullable = false, precision = 18, scale = 5) private BigDecimal holdQuantity;
    @Column(name = "lost_quantity", nullable = false, precision = 18, scale = 5) private BigDecimal lostQuantity;
    @Column(name = "usable_quantity", nullable = false, precision = 18, scale = 5) private BigDecimal usableQuantity;
    @Column(name = "defect_percentage", precision = 9, scale = 4) private BigDecimal defectPercentage;
    @Column(name = "unit_price", precision = 18, scale = 4) private BigDecimal unitPrice;
    @Column(length = 10) private String currency;
    @Column(name = "damage_amount", precision = 18, scale = 4) private BigDecimal damageAmount;
    @Enumerated(EnumType.STRING) @Column(name = "qc_result", nullable = false, length = 30) private QcResultStatus qcResult;
    @Column(length = 1000) private String remark;
    @OneToMany(mappedBy = "inspectionItem", cascade = CascadeType.ALL, orphanRemoval = true) private List<QcIssueCaseEntity> issues = new ArrayList<>();
}
