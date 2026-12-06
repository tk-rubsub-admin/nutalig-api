package com.nutalig.service;

import com.nutalig.entity.ScheduledJobExecutionEntity;
import com.nutalig.repository.ScheduledJobExecutionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;

@Service
@RequiredArgsConstructor
public class ScheduledJobExecutionService {
    private final ScheduledJobExecutionRepository repository;

    public ScheduledJobExecutionEntity execute(String jobName, String jobGroup, String triggerType,
                                                Callable<Integer> task) {
        LocalDateTime startedAt = LocalDateTime.now();
        ScheduledJobExecutionEntity execution = new ScheduledJobExecutionEntity();
        execution.setJobName(jobName);
        execution.setJobGroup(jobGroup);
        execution.setTriggerType(triggerType);
        execution.setStatus("RUNNING");
        execution.setStartedAt(startedAt);
        execution.setCreatedAt(startedAt);
        execution = repository.save(execution);

        try {
            Integer result = task.call();
            int processed = result == null ? 0 : result;
            complete(execution, "SUCCESS", processed, 0, null);
        } catch (Exception exception) {
            complete(execution, "FAILED", 0, 1, exception.getMessage());
        }
        return repository.save(execution);
    }

    private void complete(ScheduledJobExecutionEntity execution, String status, int successCount,
                          int failedCount, String errorMessage) {
        LocalDateTime completedAt = LocalDateTime.now();
        execution.setStatus(status);
        execution.setCompletedAt(completedAt);
        execution.setDurationMs(Duration.between(execution.getStartedAt(), completedAt).toMillis());
        execution.setProcessedCount(successCount + failedCount);
        execution.setSuccessCount(successCount);
        execution.setFailedCount(failedCount);
        execution.setErrorMessage(errorMessage);
    }
}
