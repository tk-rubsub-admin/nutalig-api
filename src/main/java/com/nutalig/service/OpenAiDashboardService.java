package com.nutalig.service;

import com.nutalig.config.OpenAiProperties;
import com.nutalig.dto.openai.OpenAiDashboardSummaryDto;
import com.nutalig.entity.OpenAiUsageSyncRunEntity;
import com.nutalig.repository.AiPromptLogRepository;
import com.nutalig.repository.OpenAiCostDailyRepository;
import com.nutalig.repository.OpenAiUsageDailyRepository;
import com.nutalig.repository.OpenAiUsageSyncRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OpenAiDashboardService {
    private final OpenAiProperties properties;
    private final OpenAiUsageDailyRepository usageRepository;
    private final OpenAiCostDailyRepository costRepository;
    private final OpenAiUsageSyncRunRepository runRepository;
    private final AiPromptLogRepository requestLogRepository;

    public OpenAiDashboardSummaryDto summary(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("startDate and endDate are required and endDate must not be before startDate");
        }
        String projectId = properties.getProjectId();
        if (projectId == null || projectId.trim().isEmpty()) {
            throw new IllegalStateException("openai.project-id must be configured for dashboard");
        }
        projectId = projectId.trim();
        List<Object[]> usage = usageRepository.summarize(projectId, startDate, endDate);
        Object[] u = usage.isEmpty() ? new Object[]{0L, 0L, 0L, 0L, 0L} : usage.get(0);
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime end = endDate.plusDays(1).atStartOfDay();
        List<Object[]> local = requestLogRepository.summarizeForConfiguredProject(projectId, start, end);
        Object[] l = local.isEmpty() ? new Object[]{0L, 0, 0, 0, BigDecimal.ZERO} : local.get(0);
        if (usage.isEmpty()) {
            u = new Object[]{l[1], l[2], 0L, l[3], l[0]};
        }
        OpenAiUsageSyncRunEntity latest = runRepository.findTopByProjectIdOrderByCompletedAtDesc(projectId).orElse(null);
        long requestCount = longValue(u[4]);
        if (requestCount == 0L) requestCount = longValue(l[0]);
        return OpenAiDashboardSummaryDto.builder()
                .projectId(projectId).startDate(startDate.toString()).endDate(endDate.toString())
                .inputTokens(longValue(u[0])).outputTokens(longValue(u[1])).cachedInputTokens(longValue(u[2]))
                .totalTokens(longValue(u[3])).totalRequests(requestCount)
                .actualCost(costRepository.sumAmount(projectId, startDate, endDate))
                .estimatedCost(decimal(l[4])).currency("usd")
                .lastSyncedAt(latest == null || latest.getCompletedAt() == null ? null : latest.getCompletedAt().toString())
                .syncStatus(latest == null ? null : latest.getStatus()).build();
    }

    private long longValue(Object value) { return value instanceof Number n ? n.longValue() : 0L; }
    private BigDecimal decimal(Object value) { return value instanceof BigDecimal d ? d : value == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(value)); }
}
