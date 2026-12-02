package com.nutalig.repository;

import com.nutalig.entity.OpenAiUsageSyncRunEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.Optional;

public interface OpenAiUsageSyncRunRepository extends JpaRepository<OpenAiUsageSyncRunEntity, Long> {
    Optional<OpenAiUsageSyncRunEntity> findTopByProjectIdAndStartDateAndEndDateOrderByStartedAtDesc(String projectId, LocalDate startDate, LocalDate endDate);
    Optional<OpenAiUsageSyncRunEntity> findTopByProjectIdOrderByCompletedAtDesc(String projectId);
}
