package com.nutalig.dto;
import lombok.Data; import java.math.BigDecimal;
@Data public class BillingInvoiceDto { private String invoiceNo, invoiceDocDate, invoiceDueDate; private Integer installmentNo, installmentCount; private BigDecimal subtotal, discount, amount, vat, grandTotal, paidTotal, outstandingTotal; }
