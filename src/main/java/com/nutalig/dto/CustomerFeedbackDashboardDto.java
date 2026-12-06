package com.nutalig.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class CustomerFeedbackDashboardDto {
    private LocalDate startDate;
    private LocalDate endDate;
    private long totalSurveys;
    private long respondedSurveys;
    private long pendingSurveys;
    private long expiredSurveys;
    private BigDecimal averageRating;
    private BigDecimal responseRate;
}
