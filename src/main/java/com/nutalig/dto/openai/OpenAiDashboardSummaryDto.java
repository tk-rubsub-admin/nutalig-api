package com.nutalig.dto.openai;

import lombok.Builder;
import lombok.Getter;
import java.math.BigDecimal;

@Getter
@Builder
public class OpenAiDashboardSummaryDto {
    private String projectId;
    private String startDate;
    private String endDate;
    private long inputTokens;
    private long outputTokens;
    private long cachedInputTokens;
    private long totalTokens;
    private long totalRequests;
    private BigDecimal actualCost;
    private BigDecimal estimatedCost;
    private String currency;
    private String lastSyncedAt;
    private String syncStatus;
}
