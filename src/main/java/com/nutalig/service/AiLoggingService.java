package com.nutalig.service;

import com.nutalig.dto.ai.AiResponse;
import com.nutalig.entity.AiPromptLogEntity;
import com.nutalig.repository.AiPromptLogRepository;
import com.nutalig.config.OpenAiProperties;
import com.nutalig.client.OpenAiClientException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiLoggingService {

    private final AiPromptLogRepository aiPromptLogRepository;
    private final OpenAiProperties openAiProperties;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logPrompt(String promptCode, AiResponse aiResponse, long responseTimeMs) {
        log.info("Add log prompt {}", promptCode);

        BigDecimal cost = estimateCost(aiResponse.getInputTokens(), aiResponse.getOutputTokens());

        AiPromptLogEntity log = new AiPromptLogEntity();

        log.setPromptCode(promptCode);
        log.setProvider("openai");
        log.setEndpoint("/chat/completions");
        log.setProjectId(requiredProjectId());
        log.setFeatureCode(promptCode);
        log.setModel(aiResponse.getModel());
        log.setOpenaiRequestId(aiResponse.getOpenaiRequestId());
        log.setStatus("SUCCESS");
        log.setInputTokens(aiResponse.getInputTokens());
        log.setOutputTokens(aiResponse.getOutputTokens());
        log.setTotalTokens(aiResponse.getTotalTokens());
        log.setCachedInputTokens(aiResponse.getCachedInputTokens());
        log.setCostEstimate(cost);
        log.setResponseTimeMs(responseTimeMs);
        log.setRequestedAt(LocalDateTime.now().minus(responseTimeMs, ChronoUnit.MILLIS));
        log.setCompletedAt(LocalDateTime.now());

        aiPromptLogRepository.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logFailure(String promptCode, RuntimeException exception, long responseTimeMs) {
        AiPromptLogEntity log = new AiPromptLogEntity();
        log.setProvider("openai");
        log.setEndpoint("/chat/completions");
        log.setProjectId(requiredProjectId());
        log.setPromptCode(promptCode);
        log.setFeatureCode(promptCode);
        log.setStatus(status(exception));
        if (exception instanceof OpenAiClientException clientException) {
            log.setHttpStatus(clientException.getHttpStatus());
            log.setErrorType("OPENAI_HTTP_ERROR");
        } else {
            log.setErrorType(exception.getClass().getSimpleName());
        }
        log.setErrorMessage(exception.getMessage());
        log.setResponseTimeMs(responseTimeMs);
        log.setRequestedAt(LocalDateTime.now().minus(responseTimeMs, ChronoUnit.MILLIS));
        log.setCompletedAt(LocalDateTime.now());
        aiPromptLogRepository.save(log);
    }

    private String status(RuntimeException exception) {
        if (exception instanceof OpenAiClientException clientException) {
            return Integer.valueOf(429).equals(clientException.getHttpStatus()) ? "RATE_LIMITED" : "FAILED";
        }
        String message = exception.getMessage();
        return message != null && message.toLowerCase().contains("timeout") ? "TIMEOUT" : "FAILED";
    }

    private BigDecimal estimateCost(int input, int output) {
        return BigDecimal.valueOf(input).multiply(BigDecimal.valueOf(0.0000004))
                .add(BigDecimal.valueOf(output).multiply(BigDecimal.valueOf(0.0000016)));
    }

    private String requiredProjectId() {
        String projectId = openAiProperties.getProjectId();
        if (projectId == null || projectId.trim().isEmpty()) {
            throw new IllegalStateException("openai.project-id must be configured for request logging");
        }
        return projectId.trim();
    }
}
