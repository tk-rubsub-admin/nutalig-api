package com.nutalig.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.client.OpenAiAdminClient;
import com.nutalig.config.OpenAiProperties;
import com.nutalig.entity.OpenAiCostDailyEntity;
import com.nutalig.entity.OpenAiUsageDailyEntity;
import com.nutalig.entity.OpenAiUsageSyncRunEntity;
import com.nutalig.entity.ScheduledJobExecutionEntity;
import com.nutalig.repository.OpenAiCostDailyRepository;
import com.nutalig.repository.OpenAiUsageDailyRepository;
import com.nutalig.repository.OpenAiUsageSyncRunRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

@Slf4j
@Service
@RequiredArgsConstructor
public class OpenAiUsageSyncService {
    private final OpenAiProperties properties;
    private final OpenAiAdminClient adminClient;
    private final OpenAiUsageSyncRunRepository runRepository;
    private final OpenAiUsageDailyRepository usageRepository;
    private final OpenAiCostDailyRepository costRepository;
    private final ObjectMapper objectMapper;
    private final ScheduledJobExecutionService executionService;

    public OpenAiUsageSyncRunEntity sync(LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("startDate and endDate are required and endDate must not be before startDate");
        }
        String projectId = normalized(properties.getProjectId());
        OpenAiUsageSyncRunEntity run = newRun(projectId == null ? "" : projectId, startDate, endDate);
        if (projectId == null) {
            return fail(run, "openai.project-id must be configured for usage sync");
        }
        try {
            Instant start = startDate.atStartOfDay(ZoneOffset.UTC).toInstant();
            Instant end = endDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            Map<String, Object> usage = adminClient.usageCompletions(start, end);
            Map<String, Object> costs = adminClient.costs(start, end);
            AtomicInteger inserted = new AtomicInteger();
            AtomicInteger skipped = new AtomicInteger();
            int usageCount = flatten(usage).size();
            int costCount = flatten(costs).size();
            flatten(usage).forEach(record -> upsertUsage(record, projectId, inserted, skipped));
            flatten(costs).forEach(record -> upsertCost(record, projectId, inserted, skipped));
            run.setStatus(skipped.get() > 0 ? "PARTIAL" : "SUCCESS");
            run.setUsageRecordsFetched(usageCount);
            run.setCostRecordsFetched(costCount);
            run.setRecordsInserted(inserted.get());
            run.setRecordsSkipped(skipped.get());
            run.setCompletedAt(LocalDateTime.now());
            return runRepository.save(run);
        } catch (RuntimeException e) {
            log.error("OpenAI usage sync failed for project {}", projectId, e);
            return fail(run, e.getMessage());
        }
    }

    @Scheduled(cron = "${openai.usage-sync.cron}")
    public void scheduledSync() {
        if (!properties.getUsageSync().isEnabled()) return;
        executionService.execute("OPENAI_USAGE_SYNC", "OPENAI", "SCHEDULED", this::runConfiguredSync);
    }

    public ScheduledJobExecutionEntity runManualJob() {
        return executionService.execute("OPENAI_USAGE_SYNC", "OPENAI", "MANUAL", this::runConfiguredSync);
    }

    private int runConfiguredSync() {
        LocalDate end = LocalDate.now(ZoneOffset.UTC);
        OpenAiUsageSyncRunEntity result = sync(
                end.minusDays(Math.max(0, properties.getUsageSync().getLookbackDays() - 1)), end);
        if ("FAILED".equals(result.getStatus())) {
            throw new IllegalStateException(result.getErrorMessage());
        }
        return result.getRecordsInserted() == null ? 0 : result.getRecordsInserted();
    }

    private OpenAiUsageSyncRunEntity newRun(String projectId, LocalDate start, LocalDate end) {
        OpenAiUsageSyncRunEntity run = new OpenAiUsageSyncRunEntity();
        run.setProjectId(projectId);
        run.setStartDate(start);
        run.setEndDate(end);
        run.setStatus("RUNNING");
        run.setStartedAt(LocalDateTime.now());
        run.setCreatedAt(LocalDateTime.now());
        return runRepository.save(run);
    }

    private OpenAiUsageSyncRunEntity fail(OpenAiUsageSyncRunEntity run, String message) {
        run.setStatus("FAILED");
        run.setErrorMessage(message);
        run.setCompletedAt(LocalDateTime.now());
        return runRepository.save(run);
    }

    private void upsertUsage(Map<String, Object> record, String projectId, AtomicInteger inserted, AtomicInteger skipped) {
        if (!matchesProject(record, projectId)) { skipped.incrementAndGet(); return; }
        LocalDate date = recordDate(record);
        if (date == null) { skipped.incrementAndGet(); return; }
        String model = Optional.ofNullable(text(record, "model")).orElse("");
        String apiType = Optional.ofNullable(firstText(record, "api_type", "api_type_name", "endpoint")).orElse("");
        String key = key(record, date, model, apiType);
        Optional<OpenAiUsageDailyEntity> existing = usageRepository.findByProjectIdAndUsageDateAndModelAndApiTypeAndSourceRecordKey(projectId, date, model, apiType, key);
        OpenAiUsageDailyEntity entity = existing.orElseGet(OpenAiUsageDailyEntity::new);
        if (existing.isEmpty()) inserted.incrementAndGet();
        entity.setProjectId(projectId); entity.setUsageDate(date); entity.setModel(model); entity.setApiType(apiType);
        entity.setInputTokens(number(record, "input_tokens", "prompt_tokens"));
        entity.setOutputTokens(number(record, "output_tokens", "completion_tokens"));
        entity.setCachedInputTokens(number(record, "input_cached_tokens", "cached_input_tokens", "cached_tokens"));
        long totalTokens = number(record, "total_tokens");
        if (totalTokens == 0L) totalTokens = entity.getInputTokens() + entity.getOutputTokens();
        entity.setTotalTokens(totalTokens);
        entity.setRequestCount(number(record, "num_model_requests", "request_count", "requests"));
        entity.setSource("OPENAI_USAGE"); entity.setSourceRecordKey(key); entity.setRawPayload(json(record));
        if (entity.getCreatedAt() == null) entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now()); usageRepository.save(entity);
    }

    private void upsertCost(Map<String, Object> record, String projectId, AtomicInteger inserted, AtomicInteger skipped) {
        if (!matchesProject(record, projectId)) { skipped.incrementAndGet(); return; }
        LocalDate date = recordDate(record);
        if (date == null) { skipped.incrementAndGet(); return; }
        Map amount = record.get("amount") instanceof Map m ? m : null;
        BigDecimal value = decimal(amount == null ? record.get("amount") : amount.get("value"));
        if (value == null) { skipped.incrementAndGet(); return; }
        String currency = amount == null ? firstText(record, "currency") : text(amount, "currency");
        if (currency == null) currency = "usd";
        String line = Optional.ofNullable(firstText(record, "line_item", "line_item_type", "type")).orElse("");
        String model = Optional.ofNullable(text(record, "model")).orElse(""); String key = key(record, date, line, model, currency);
        Optional<OpenAiCostDailyEntity> existing = costRepository.findByProjectIdAndUsageDateAndLineItemTypeAndModelAndCurrencyAndSourceRecordKey(projectId, date, line, model, currency, key);
        OpenAiCostDailyEntity entity = existing.orElseGet(OpenAiCostDailyEntity::new);
        if (existing.isEmpty()) inserted.incrementAndGet();
        entity.setProjectId(projectId); entity.setUsageDate(date); entity.setLineItemType(line); entity.setModel(model);
        entity.setAmount(value); entity.setCurrency(currency); entity.setSourceRecordKey(key); entity.setRawPayload(json(record));
        if (entity.getCreatedAt() == null) entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now()); costRepository.save(entity);
    }

    private List<Map<String, Object>> flatten(Object value) {
        return flatten(value, Map.of());
    }

    private List<Map<String, Object>> flatten(Object value, Map<String, Object> inherited) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> current = new HashMap<>(inherited);
            for (String field : List.of("start_time", "end_time", "timestamp", "project_id", "model")) {
                if (map.containsKey(field)) current.put(field, map.get(field));
            }
            Object data = map.get("data"); Object results = map.get("results");
            if (data instanceof Collection<?> c) c.forEach(v -> result.addAll(flatten(v, current)));
            else if (results instanceof Collection<?> c) c.forEach(v -> result.addAll(flatten(v, current)));
            else {
                Map<String, Object> record = new HashMap<>(current);
                record.putAll((Map<String, Object>) map);
                result.add(record);
            }
        } else if (value instanceof Collection<?> collection) collection.forEach(v -> result.addAll(flatten(v, inherited)));
        return result;
    }

    private boolean matchesProject(Map<String, Object> record, String projectId) {
        String returned = firstText(record, "project_id", "projectId");
        return returned == null || projectId.equals(returned);
    }
    private LocalDate recordDate(Map<String, Object> record) {
        Number timestamp = numberObject(record, "start_time", "timestamp", "date");
        if (timestamp == null) return null;
        long value = timestamp.longValue();
        if (value > 100_000_000_000L) value /= 1000;
        return Instant.ofEpochSecond(value).atZone(ZoneOffset.UTC).toLocalDate();
    }
    private String key(Map<String, Object> record, Object... parts) {
        String source = String.join("|", Arrays.stream(parts).map(String::valueOf).toList()) + "|" + json(record);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest) result.append(String.format("%02x", value));
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
    private Long number(Map<String, Object> m, String... names) { Number n = numberObject(m, names); return n == null ? 0L : n.longValue(); }
    private Number numberObject(Map<String, Object> m, String... names) { for (String n : names) if (m.get(n) instanceof Number v) return v; return null; }
    private BigDecimal decimal(Object value) { try { return value == null ? null : new BigDecimal(String.valueOf(value)); } catch (NumberFormatException e) { return null; } }
    private String firstText(Map<String, Object> m, String... names) { for (String n : names) { String v = text(m, n); if (v != null) return v; } return null; }
    private String text(Map<String, Object> m, String name) { Object v = m.get(name); return v == null ? null : String.valueOf(v); }
    private String normalized(String v) { return v == null || v.trim().isEmpty() ? null : v.trim(); }
    private String json(Object value) { try { return objectMapper.writeValueAsString(value); } catch (JsonProcessingException e) { return String.valueOf(value); } }
}
