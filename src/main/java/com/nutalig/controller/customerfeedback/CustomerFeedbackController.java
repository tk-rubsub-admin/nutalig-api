package com.nutalig.controller.customerfeedback;

import com.nutalig.controller.customerfeedback.request.SubmitCustomerFeedbackRequest;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.dto.CustomerFeedbackDashboardDto;
import com.nutalig.dto.CustomerFeedbackSurveyDto;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.CustomerFeedbackSurveyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
public class CustomerFeedbackController {
    private final CustomerFeedbackSurveyService surveyService;

    @GetMapping("/v1/public/customer-feedback/{token}")
    public GeneralResponse<CustomerFeedbackSurveyDto> resolve(@PathVariable String token)
            throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, surveyService.resolvePublic(token));
    }

    @PostMapping("/v1/public/customer-feedback/{token}/response")
    public GeneralResponse<CustomerFeedbackSurveyDto> submit(
            @PathVariable String token,
            @Valid @RequestBody SubmitCustomerFeedbackRequest request,
            HttpServletRequest httpRequest
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, surveyService.submitPublic(token, request, httpRequest));
    }

    @GetMapping("/v1/customer-feedback/dashboard")
    @PreAuthorize("hasAnyAuthority('ROLE_SUPER_ADMIN','ROLE_ADMIN','ROLE_SALES','ROLE_SALES_MANAGER','ROLE_PROCUREMENT','ROLE_PROCUREMENT_MANAGER','ROLE_STORE','ROLE_STORE_MANAGER')")
    public GeneralResponse<CustomerFeedbackDashboardDto> dashboard(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate
    ) throws InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, surveyService.dashboard(parse(startDate), parse(endDate)));
    }

    @GetMapping("/v1/customer-feedback")
    @PreAuthorize("hasAnyAuthority('ROLE_SUPER_ADMIN','ROLE_ADMIN','ROLE_SALES','ROLE_SALES_MANAGER','ROLE_PROCUREMENT','ROLE_PROCUREMENT_MANAGER','ROLE_STORE','ROLE_STORE_MANAGER')")
    public GeneralResponse<List<CustomerFeedbackSurveyDto>> list(
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate
    ) throws InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, surveyService.list(parse(startDate), parse(endDate)));
    }

    @PostMapping("/v1/customer-feedback/{salesOrderNo}/resend")
    @PreAuthorize("hasAnyAuthority('ROLE_SUPER_ADMIN','ROLE_ADMIN','ROLE_SALES','ROLE_SALES_MANAGER','ROLE_PROCUREMENT','ROLE_PROCUREMENT_MANAGER','ROLE_STORE','ROLE_STORE_MANAGER')")
    public GeneralResponse<CustomerFeedbackSurveyDto> resend(@PathVariable String salesOrderNo)
            throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, surveyService.resend(salesOrderNo));
    }

    private LocalDate parse(String value) throws InvalidRequestException {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidRequestException("Date must use yyyy-MM-dd format");
        }
    }
}
