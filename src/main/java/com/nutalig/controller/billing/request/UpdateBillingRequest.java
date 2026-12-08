package com.nutalig.controller.billing.request;
import lombok.Data; import java.time.LocalDate; import java.util.List;
@Data public class UpdateBillingRequest { private LocalDate docDate, dueDate; private List<String> invoiceNos; private String remark; }
