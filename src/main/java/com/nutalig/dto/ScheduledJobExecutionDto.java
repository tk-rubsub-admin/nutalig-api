package com.nutalig.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ScheduledJobExecutionDto {
    private Long id;
    private String jobName;
    private String jobGroup;
    private String status;
    private String triggerType;
    private LocalDateTime startedAt;
    private LocalDateTime completedAt;
    private Long durationMs;
    private Integer processedCount;
    private Integer successCount;
    private Integer failedCount;
    private String errorMessage;
}
