package com.nutalig.client;

import com.nutalig.config.OpenAiProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** Client for organization-level OpenAI endpoints. Project scope is never caller supplied. */
@Component
@RequiredArgsConstructor
public class OpenAiAdminClient {

    private final OpenAiProperties properties;

    private WebClient client() {
        String key = properties.getAdminApiKey();
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalStateException("openai.admin-api-key must be configured for usage sync");
        }
        return WebClient.builder()
                .baseUrl(properties.getBaseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + key.trim())
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .build();
    }

    public Map<String, Object> usageCompletions(Instant start, Instant end) {
        return getAllPages("/organization/usage/completions", start, end);
    }

    public Map<String, Object> costs(Instant start, Instant end) {
        return getAllPages("/organization/costs", start, end);
    }

    private Map<String, Object> getAllPages(String path, Instant start, Instant end) {
        Map<String, Object> aggregated = new LinkedHashMap<>();
        List<Object> records = new ArrayList<>();
        String page = null;
        int pageCount = 0;
        do {
            Map<String, Object> response = get(path, start, end, page);
            Object data = response.get("data");
            if (data instanceof List<?> list) records.addAll(list);
            else if (data != null) records.add(data);
            aggregated.putAll(response);

            boolean hasMore = Boolean.TRUE.equals(response.get("has_more"));
            String nextPage = response.get("next_page") == null
                    ? null : String.valueOf(response.get("next_page"));
            if (!hasMore || nextPage == null || nextPage.isBlank() || nextPage.equals(page)) {
                break;
            }
            page = nextPage;
            pageCount++;
            if (pageCount >= 100) {
                throw new IllegalStateException("OpenAI pagination exceeded 100 pages for " + path);
            }
        } while (true);
        aggregated.put("data", records);
        aggregated.put("has_more", false);
        aggregated.remove("next_page");
        return aggregated;
    }

    private Map<String, Object> get(String path, Instant start, Instant end, String page) {
        String projectId = properties.getProjectId();
        if (projectId == null || projectId.trim().isEmpty()) {
            throw new IllegalStateException("openai.project-id must be configured for usage sync");
        }
        return client().get().uri(builder -> {
                    builder.path(path)
                            .queryParam("start_time", start.getEpochSecond())
                            .queryParam("end_time", end.getEpochSecond())
                            .queryParam("project_ids[]", projectId.trim());
                    if (page != null && !page.isBlank()) builder.queryParam("page", page);
                    return builder.build();
                })
                .retrieve().bodyToMono(Map.class).block();
    }
}
