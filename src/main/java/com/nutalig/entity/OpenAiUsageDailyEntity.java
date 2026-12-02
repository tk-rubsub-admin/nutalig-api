package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "openai_usage_daily")
public class OpenAiUsageDailyEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "project_id", nullable = false) private String projectId;
    @Column(name = "usage_date", nullable = false) private LocalDate usageDate;
    private String model;
    @Column(name = "api_type") private String apiType;
    @Column(name = "input_tokens") private Long inputTokens = 0L;
    @Column(name = "output_tokens") private Long outputTokens = 0L;
    @Column(name = "cached_input_tokens") private Long cachedInputTokens = 0L;
    @Column(name = "total_tokens") private Long totalTokens = 0L;
    @Column(name = "request_count") private Long requestCount = 0L;
    @Column(nullable = false) private String source;
    @Column(name = "source_record_key", nullable = false) private String sourceRecordKey;
    @Column(name = "raw_payload", columnDefinition = "TEXT") private String rawPayload;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt;
}
