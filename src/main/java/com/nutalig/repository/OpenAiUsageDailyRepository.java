package com.nutalig.repository;

import com.nutalig.entity.OpenAiUsageDailyEntity;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.*;

public interface OpenAiUsageDailyRepository extends JpaRepository<OpenAiUsageDailyEntity, Long> {
    Optional<OpenAiUsageDailyEntity> findByProjectIdAndUsageDateAndModelAndApiTypeAndSourceRecordKey(String projectId, LocalDate date, String model, String apiType, String sourceRecordKey);

    @Query("select coalesce(sum(u.inputTokens),0), coalesce(sum(u.outputTokens),0), coalesce(sum(u.cachedInputTokens),0), coalesce(sum(u.totalTokens),0), coalesce(sum(u.requestCount),0) from OpenAiUsageDailyEntity u where u.projectId = :projectId and u.usageDate between :startDate and :endDate")
    List<Object[]> summarize(@Param("projectId") String projectId, @Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate);
}
