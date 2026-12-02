package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;
import java.math.BigDecimal;

@Data
@Table(name = "openai_request_log", indexes = {
        @Index(name = "idx_openai_request_log_project_date", columnList = "project_id, created_at"),
        @Index(name = "idx_openai_request_log_model_date", columnList = "model, created_at"),
        @Index(name = "idx_openai_request_log_prompt_date", columnList = "prompt_code, created_at"),
        @Index(name = "idx_openai_request_log_status_date", columnList = "status, created_at")
})
@Entity(name = "AiPromptLog")
public class AiPromptLogEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "prompt_code")
    private String promptCode;

    private String provider;
    private String endpoint;
    private String projectId;
    private String featureCode;
    private String model;
    private String openaiRequestId;
    private String userId;
    private String status;
    private Integer httpStatus;
    private Integer totalTokens;
    private Integer cachedInputTokens;
    private String errorType;
    private String errorCode;
    private String errorMessage;

    @Column(name = "input_tokens")
    private Integer inputTokens;

    @Column(name = "output_tokens")
    private Integer outputTokens;

    @Column(name = "cost_estimate")
    private BigDecimal costEstimate;

    @Column(name = "response_time_ms")
    private Long responseTimeMs;

    @Column(name = "created_at")
    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime requestedAt;
    private LocalDateTime completedAt;
}
