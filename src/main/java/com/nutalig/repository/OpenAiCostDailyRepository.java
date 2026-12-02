package com.nutalig.repository;

import com.nutalig.entity.OpenAiCostDailyEntity;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.util.*;

public interface OpenAiCostDailyRepository extends JpaRepository<OpenAiCostDailyEntity, Long> {
    Optional<OpenAiCostDailyEntity> findByProjectIdAndUsageDateAndLineItemTypeAndModelAndCurrencyAndSourceRecordKey(String projectId, LocalDate date, String lineItemType, String model, String currency, String sourceRecordKey);

    @Query("select coalesce(sum(c.amount),0) from OpenAiCostDailyEntity c where c.projectId = :projectId and c.usageDate between :startDate and :endDate")
    BigDecimal sumAmount(@Param("projectId") String projectId, @Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate);
}
