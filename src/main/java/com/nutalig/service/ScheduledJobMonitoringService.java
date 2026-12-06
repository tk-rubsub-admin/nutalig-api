package com.nutalig.service;

import com.nutalig.config.AppProperties;
import com.nutalig.config.OpenAiProperties;
import com.nutalig.dto.ScheduledJobExecutionDto;
import com.nutalig.dto.ScheduledJobStatusDto;
import com.nutalig.entity.ScheduledJobExecutionEntity;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.schedule.RfqAutoAssignmentScheduler;
import com.nutalig.schedule.RfqPendingAcceptanceScheduler;
import com.nutalig.schedule.RfqPendingSupplierQuotedScheduler;
import com.nutalig.repository.ScheduledJobExecutionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ScheduledJobMonitoringService {
    public static final String RFQ_AUTO_ASSIGNMENT = "RFQ_AUTO_ASSIGNMENT";
    public static final String RFQ_PENDING_ACCEPTANCE = "RFQ_PENDING_ACCEPTANCE";
    public static final String RFQ_PENDING_SUPPLIER_QUOTED = "RFQ_PENDING_SUPPLIER_QUOTED";
    public static final String OPENAI_USAGE_SYNC = "OPENAI_USAGE_SYNC";

    private static final String JOB_GROUP = "SYSTEM";
    private final ScheduledJobExecutionRepository repository;
    private final ScheduledJobExecutionService executionService;
    private final RfqAutoAssignmentScheduler autoAssignmentScheduler;
    private final RfqPendingAcceptanceScheduler pendingAcceptanceScheduler;
    private final RfqPendingSupplierQuotedScheduler pendingSupplierQuotedScheduler;
    private final OpenAiUsageSyncService openAiUsageSyncService;
    private final AppProperties appProperties;
    private final OpenAiProperties openAiProperties;

    public List<ScheduledJobStatusDto> getStatuses() {
        return List.of(
                status(RFQ_AUTO_ASSIGNMENT, "RFQ", appProperties.getRfqAutoAssignment().getCron(), appProperties.getRfqAutoAssignment().isEnabled()),
                status(RFQ_PENDING_ACCEPTANCE, "RFQ", appProperties.getRfqPendingAcceptance().getCron(), appProperties.getRfqPendingAcceptance().isEnabled()),
                status(RFQ_PENDING_SUPPLIER_QUOTED, "RFQ", appProperties.getRfqPendingSupplierQuoted().getCron(), appProperties.getRfqPendingSupplierQuoted().isEnabled()),
                status(OPENAI_USAGE_SYNC, "OPENAI", openAiProperties.getUsageSync().getCron(), openAiProperties.getUsageSync().isEnabled())
        );
    }

    public Page<ScheduledJobExecutionDto> getExecutions(String jobName, int page, int pageSize) throws InvalidRequestException {
        validateJobName(jobName);
        Page<ScheduledJobExecutionEntity> executions = repository.findByJobNameOrderByStartedAtDesc(
                jobName, PageRequest.of(Math.max(0, page - 1), Math.min(Math.max(pageSize, 1), 100), Sort.by(Sort.Direction.DESC, "startedAt")));
        return executions.map(this::toDto);
    }

    public ScheduledJobExecutionDto runManually(String jobName) throws InvalidRequestException {
        validateJobName(jobName);
        ScheduledJobExecutionEntity execution = switch (jobName) {
            case RFQ_AUTO_ASSIGNMENT -> executionService.execute(jobName, JOB_GROUP, "MANUAL",
                    autoAssignmentScheduler::runAutoAssignment);
            case RFQ_PENDING_ACCEPTANCE -> executionService.execute(jobName, JOB_GROUP, "MANUAL",
                    () -> pendingAcceptanceScheduler.runPendingAcceptanceCollection().size());
            case RFQ_PENDING_SUPPLIER_QUOTED -> executionService.execute(jobName, JOB_GROUP, "MANUAL",
                    () -> pendingSupplierQuotedScheduler.runPendingSupplierQuotedCollection().size());
            case OPENAI_USAGE_SYNC -> openAiUsageSyncService.runManualJob();
            default -> throw new InvalidRequestException("Unknown scheduled job: " + jobName);
        };
        return toDto(execution);
    }

    private ScheduledJobStatusDto status(String jobName, String group, String schedule, boolean enabled) {
        ScheduledJobStatusDto dto = new ScheduledJobStatusDto();
        dto.setJobName(jobName);
        dto.setJobGroup(group);
        dto.setSchedule(schedule);
        dto.setEnabled(enabled);
        repository.findTop20ByJobNameOrderByStartedAtDesc(jobName).stream().findFirst().ifPresent(execution -> {
            dto.setLatestStatus(execution.getStatus());
            dto.setLatestStartedAt(execution.getStartedAt());
            dto.setLatestCompletedAt(execution.getCompletedAt());
            dto.setLatestDurationMs(execution.getDurationMs());
            dto.setLatestProcessedCount(execution.getProcessedCount());
            dto.setLatestSuccessCount(execution.getSuccessCount());
            dto.setLatestFailedCount(execution.getFailedCount());
            dto.setLatestErrorMessage(execution.getErrorMessage());
        });
        return dto;
    }

    private void validateJobName(String jobName) throws InvalidRequestException {
        if (!Map.of(
                RFQ_AUTO_ASSIGNMENT, true,
                RFQ_PENDING_ACCEPTANCE, true,
                RFQ_PENDING_SUPPLIER_QUOTED, true,
                OPENAI_USAGE_SYNC, true
        ).containsKey(jobName)) {
            throw new InvalidRequestException("Unknown scheduled job: " + jobName);
        }
    }

    private ScheduledJobExecutionDto toDto(ScheduledJobExecutionEntity entity) {
        ScheduledJobExecutionDto dto = new ScheduledJobExecutionDto();
        dto.setId(entity.getId());
        dto.setJobName(entity.getJobName());
        dto.setJobGroup(entity.getJobGroup());
        dto.setStatus(entity.getStatus());
        dto.setTriggerType(entity.getTriggerType());
        dto.setStartedAt(entity.getStartedAt());
        dto.setCompletedAt(entity.getCompletedAt());
        dto.setDurationMs(entity.getDurationMs());
        dto.setProcessedCount(entity.getProcessedCount());
        dto.setSuccessCount(entity.getSuccessCount());
        dto.setFailedCount(entity.getFailedCount());
        dto.setErrorMessage(entity.getErrorMessage());
        return dto;
    }
}
