package com.nutalig.controller.billing.request;
import com.nutalig.constant.BillingStatus; import lombok.Data; import java.time.LocalDate;
@Data public class SearchBillingRequest { private String billingNo, customerId, keyword; private BillingStatus status; private LocalDate docDateStart, docDateEnd, dueDateStart, dueDateEnd; }
