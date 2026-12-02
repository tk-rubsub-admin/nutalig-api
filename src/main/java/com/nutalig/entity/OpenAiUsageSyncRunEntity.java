package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "openai_usage_sync_run")
public class OpenAiUsageSyncRunEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "project_id", nullable = false) private String projectId;
    @Column(name = "start_date", nullable = false) private LocalDate startDate;
    @Column(name = "end_date", nullable = false) private LocalDate endDate;
    @Column(nullable = false) private String status;
    @Column(name = "started_at", nullable = false) private LocalDateTime startedAt;
    @Column(name = "completed_at") private LocalDateTime completedAt;
    @Column(name = "usage_records_fetched") private Integer usageRecordsFetched = 0;
    @Column(name = "cost_records_fetched") private Integer costRecordsFetched = 0;
    @Column(name = "records_inserted") private Integer recordsInserted = 0;
    @Column(name = "records_skipped") private Integer recordsSkipped = 0;
    @Column(name = "error_message", columnDefinition = "TEXT") private String errorMessage;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
}
