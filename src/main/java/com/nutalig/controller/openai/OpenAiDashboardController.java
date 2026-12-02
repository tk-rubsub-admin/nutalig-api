package com.nutalig.controller.openai;

import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.dto.openai.OpenAiDashboardSummaryDto;
import com.nutalig.dto.openai.OpenAiUsageSyncRequest;
import com.nutalig.entity.OpenAiUsageSyncRunEntity;
import com.nutalig.service.OpenAiDashboardService;
import com.nutalig.service.OpenAiUsageSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import com.nutalig.exception.InvalidRequestException;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequestMapping("/v1/openai")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
public class OpenAiDashboardController {
    private final OpenAiDashboardService dashboardService;
    private final OpenAiUsageSyncService syncService;

    @GetMapping("/dashboard/summary")
    public GeneralResponse<OpenAiDashboardSummaryDto> summary(@RequestParam String startDate, @RequestParam String endDate) throws InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, dashboardService.summary(parse(startDate), parse(endDate)));
    }

    @PostMapping("/usage/sync")
    public GeneralResponse<OpenAiUsageSyncRunEntity> sync(@RequestBody OpenAiUsageSyncRequest request) throws InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, syncService.sync(parse(request.getStartDate()), parse(request.getEndDate())));
    }

    private LocalDate parse(String value) throws InvalidRequestException {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException | NullPointerException e) {
            throw new InvalidRequestException("Date must use yyyy-MM-dd format");
        }
    }
}
