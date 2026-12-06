package com.nutalig.repository;

import com.nutalig.entity.ScheduledJobExecutionEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ScheduledJobExecutionRepository extends JpaRepository<ScheduledJobExecutionEntity, Long> {
    List<ScheduledJobExecutionEntity> findTop20ByOrderByStartedAtDesc();
    List<ScheduledJobExecutionEntity> findTop20ByJobNameOrderByStartedAtDesc(String jobName);
    Page<ScheduledJobExecutionEntity> findByJobNameOrderByStartedAtDesc(String jobName, Pageable pageable);
}
