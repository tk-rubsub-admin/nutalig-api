package com.nutalig.controller.billing.request;

import java.math.BigDecimal;
import lombok.Data; import java.time.LocalDate; import java.util.List;
@Data public class CreateBillingRequest { private String customerId; private Long billingProfileId; private LocalDate docDate, dueDate; private List<String> invoiceNos; private BigDecimal discount; private String remark; }
