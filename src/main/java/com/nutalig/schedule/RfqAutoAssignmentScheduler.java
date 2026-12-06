package com.nutalig.schedule;

import com.nutalig.config.AppProperties;
import com.nutalig.service.RFQService;
import com.nutalig.service.ScheduledJobExecutionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class RfqAutoAssignmentScheduler {

    private final AppProperties appProperties;
    private final RFQService rfqService;
    private final ScheduledJobExecutionService executionService;

    @Scheduled(cron = "${app.rfq-auto-assignment.cron:0 0 9 * * *}", zone = "Asia/Bangkok")
    public void autoAssignOverdueNewRfqs() {
        AppProperties.RfqAutoAssignment config = appProperties.getRfqAutoAssignment();
        if (config == null || !config.isEnabled()) {
            log.debug("Skip RFQ auto assignment scheduler because it is disabled.");
            return;
        }

        executionService.execute("RFQ_AUTO_ASSIGNMENT", "RFQ", "SCHEDULED", this::runAutoAssignment);
    }

    public int runAutoAssignment() throws Exception {
        int assignedCount = rfqService.autoAssignOverdueNewRfqs();
        log.info("RFQ auto assignment scheduler completed. assignedCount={}", assignedCount);
        return assignedCount;
    }
}
