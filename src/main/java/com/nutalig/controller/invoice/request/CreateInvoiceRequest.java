package com.nutalig.controller.invoice.request;

import com.nutalig.dto.QuotationCustomerSnapshotDto;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
public class CreateInvoiceRequest {
    private String salesOrderNo;
    private LocalDate docDate;
    private LocalDate dueDate;
    private LocalDate deliveryDate;
    private String remark;
    private String customerPurchaseOrderNo;
    private BigDecimal subTotal;
    private BigDecimal discount;
    private BigDecimal amount;
    private BigDecimal vat;
    private BigDecimal grandTotal;
    private String customerPaymentTerm;
    private Integer installmentNo;
    private Integer installmentCount;
    private Long paymentScheduleId;
    private List<Item> items;
    private QuotationCustomerSnapshotDto customerSnapshot;

    @Data
    public static class Item {
        private Long salesOrderDetailId;
        private BigDecimal quantity;
    }
}
