package com.nutalig.repository;

import com.nutalig.entity.AiPromptLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface AiPromptLogRepository extends JpaRepository<AiPromptLogEntity, Long> {

    /** Legacy rows have no project id; they belong to the configured project for reporting. */
    @Query("select l from AiPromptLog l where l.projectId = :projectId or l.projectId is null order by l.createdAt desc")
    Page<AiPromptLogEntity> findForConfiguredProject(@Param("projectId") String projectId, Pageable pageable);

    @Query("select count(l), coalesce(sum(l.inputTokens),0), coalesce(sum(l.outputTokens),0), coalesce(sum(l.totalTokens),0), coalesce(sum(l.costEstimate),0) from AiPromptLog l where (l.projectId = :projectId or l.projectId is null) and l.createdAt >= :startAt and l.createdAt < :endAt")
    List<Object[]> summarizeForConfiguredProject(@Param("projectId") String projectId, @Param("startAt") LocalDateTime startAt, @Param("endAt") LocalDateTime endAt);
}
