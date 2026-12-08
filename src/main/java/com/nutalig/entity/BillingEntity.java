package com.nutalig.entity;

import com.nutalig.constant.BillingStatus;
import com.nutalig.constant.Currency;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

@Getter @Setter @Entity @Table(name="billing", indexes={
        @Index(name="idx_billing_customer_date", columnList="customer_id, doc_date"),
        @Index(name="idx_billing_status_date", columnList="status, doc_date"),
        @Index(name="idx_billing_due_date", columnList="due_date, status")})
public class BillingEntity extends AuditDateEntity {
    @Id @Column(name="billing_no", length=50) private String billingNo;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="customer_id") private CustomerEntity customer;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="billing_profile_id") private CustomerBillingProfileEntity billingProfile;
    private LocalDate docDate; private LocalDate dueDate;
    @Enumerated(EnumType.STRING) @Column(length=20) private BillingStatus status;
    @Enumerated(EnumType.STRING) @Column(length=10) private Currency currency;
    private String paymentTermCode; private String paymentTermNameSnapshot;
    @Column(columnDefinition="TEXT") private String billingCondition;
    @Column(precision=18,scale=5) private BigDecimal subtotal;
    @Column(precision=18,scale=5) private BigDecimal discount;
    @Column(precision=18,scale=5) private BigDecimal amount;
    @Column(precision=6,scale=4) private BigDecimal vatRate;
    @Column(precision=18,scale=5) private BigDecimal vat;
    @Column(precision=18,scale=5) private BigDecimal grandTotal;
    @Column(precision=18,scale=5) private BigDecimal paidTotal;
    @Column(precision=18,scale=5) private BigDecimal outstandingTotal;
    private String customerNameSnapshot, customerTaxIdSnapshot, customerBranchCodeSnapshot, customerBranchNameSnapshot;
    @Column(length=2000) private String customerAddressSnapshot;
    private String customerContactSnapshot, customerPhoneSnapshot, billingNameSnapshot;
    @Column(length=2000) private String billingAddressSnapshot;
    @Column(length=2000) private String remark, cancelReason;
    private String cancelledBy; private ZonedDateTime cancelledDate, issuedDate;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="issued_by") private UserEntity issuedBy;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="created_by") private UserEntity createdBy;
    @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="updated_by") private UserEntity updatedBy;
    @OneToMany(mappedBy="billing", cascade=CascadeType.ALL, orphanRemoval=true) @OrderBy("invoiceDocDateSnapshot asc, invoiceNo asc")
    private Set<BillingInvoiceEntity> invoices = new LinkedHashSet<>();
    public void addInvoice(BillingInvoiceEntity item) { invoices.add(item); item.setBilling(this); }
}
