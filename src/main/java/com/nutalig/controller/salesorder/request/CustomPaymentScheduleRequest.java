package com.nutalig.controller.salesorder.request;

import com.nutalig.constant.PurchaseOrderPaymentType;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
public class CustomPaymentScheduleRequest {
    private Long id;
    private BigDecimal amount;
    private BigDecimal percentage;
    private LocalDate dueDate;
    private PurchaseOrderPaymentType paymentType;
    private List<PaymentScheduleItemRequest> itemAllocations;

    @Data
    public static class PaymentScheduleItemRequest {
        private Long salesOrderDetailId;
        private BigDecimal quantity;
    }
}
