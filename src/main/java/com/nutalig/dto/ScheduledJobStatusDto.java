package com.nutalig.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ScheduledJobStatusDto {
    private String jobName;
    private String jobGroup;
    private String schedule;
    private Boolean enabled;
    private String latestStatus;
    private LocalDateTime latestStartedAt;
    private LocalDateTime latestCompletedAt;
    private Long latestDurationMs;
    private Integer latestProcessedCount;
    private Integer latestSuccessCount;
    private Integer latestFailedCount;
    private String latestErrorMessage;
}
