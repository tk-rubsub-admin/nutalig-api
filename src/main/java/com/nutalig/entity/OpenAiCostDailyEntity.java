package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@Entity
@Table(name = "openai_cost_daily")
public class OpenAiCostDailyEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "project_id", nullable = false) private String projectId;
    @Column(name = "usage_date", nullable = false) private LocalDate usageDate;
    @Column(name = "line_item_type") private String lineItemType;
    private String model;
    @Column(nullable = false, precision = 19, scale = 8) private BigDecimal amount;
    @Column(nullable = false) private String currency;
    @Column(name = "source_record_key", nullable = false) private String sourceRecordKey;
    @Column(name = "raw_payload", columnDefinition = "TEXT") private String rawPayload;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt;
}
