package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter; import lombok.Setter;
import java.math.BigDecimal; import java.time.LocalDate;

@Getter @Setter @Entity @Table(name="billing_invoice", uniqueConstraints=@UniqueConstraint(name="uk_billing_invoice", columnNames={"billing_no","invoice_no"}), indexes=@Index(name="idx_billing_invoice_invoice", columnList="invoice_no"))
public class BillingInvoiceEntity extends AuditDateEntity {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="billing_no") private BillingEntity billing;
    @ManyToOne(fetch=FetchType.LAZY, optional=false) @JoinColumn(name="invoice_no") private InvoiceEntity invoice;
    private LocalDate invoiceDocDateSnapshot, invoiceDueDateSnapshot;
    private Integer invoiceInstallmentNoSnapshot, invoiceInstallmentCountSnapshot;
    @Column(precision=18,scale=5) private BigDecimal invoiceSubtotalSnapshot, invoiceDiscountSnapshot, invoiceAmountSnapshot, invoiceVatSnapshot, invoiceGrandTotalSnapshot, invoicePaidTotalSnapshot, invoiceOutstandingTotalSnapshot;
}
