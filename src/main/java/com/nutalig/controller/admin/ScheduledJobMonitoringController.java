package com.nutalig.controller.admin;

import com.nutalig.constant.ResponseStatus;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;
import com.nutalig.dto.ScheduledJobExecutionDto;
import com.nutalig.dto.ScheduledJobStatusDto;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.ScheduledJobMonitoringService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/admin/scheduled-jobs")
@PreAuthorize("hasAuthority('ROLE_SUPER_ADMIN')")
public class ScheduledJobMonitoringController {

    private final ScheduledJobMonitoringService scheduledJobMonitoringService;

    @GetMapping
    public GeneralResponse<List<ScheduledJobStatusDto>> statuses() {
        return new GeneralResponse<>(ResponseStatus.SUCCESS, scheduledJobMonitoringService.getStatuses());
    }

    @GetMapping("/{jobName}/executions")
    public GeneralResponse<Pageable<ScheduledJobExecutionDto>> executions(
            @PathVariable String jobName,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize
    ) throws InvalidRequestException {
        Page<ScheduledJobExecutionDto> result = scheduledJobMonitoringService.getExecutions(jobName, page, pageSize);
        Pageable<ScheduledJobExecutionDto> response = new Pageable<>();
        response.setRecords(result.getContent());
        response.setPagination(Pagination.build(result));
        return new GeneralResponse<>(ResponseStatus.SUCCESS, response);
    }

    @PostMapping("/{jobName}/run")
    public GeneralResponse<ScheduledJobExecutionDto> run(@PathVariable String jobName) throws InvalidRequestException {
        return new GeneralResponse<>(ResponseStatus.SUCCESS, scheduledJobMonitoringService.runManually(jobName));
    }
}
