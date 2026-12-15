package com.nutalig.controller.salesorder.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class ReplacePaymentPlanRequest {
    @NotNull
    private InputMode inputMode;
    @NotEmpty
    @Valid
    private List<CustomPaymentScheduleRequest> schedules;

    public enum InputMode { AMOUNT, PERCENTAGE, QUANTITY }
}
