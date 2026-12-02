package com.nutalig.client;

import com.nutalig.dto.ai.AiRequest;
import com.nutalig.dto.ai.AiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OpenAiClient {

    private final WebClient openAiWebClient;

    public AiResponse call(AiRequest request) {

        Map<String, Object> body = Map.of(
                "model", request.getModel(),
                "temperature", request.getTemperature(),
                "messages", List.of(
                        Map.of("role", "system", "content", request.getSystemPrompt()),
                        Map.of("role", "user", "content", request.getUserPrompt())
                )
        );

        Map response;
        try {
            response = openAiWebClient.post().uri("/chat/completions").bodyValue(body)
                    .retrieve().bodyToMono(Map.class).block();
        } catch (WebClientResponseException e) {
            throw new OpenAiClientException(e.getStatusCode().value(), e.getResponseBodyAsString(), e);
        } catch (RuntimeException e) {
            throw new OpenAiClientException(null, e.getMessage(), e);
        }

        Map choice = ((List<Map>) response.get("choices")).get(0);
        Map message = (Map) choice.get("message");

        String content = (String) message.get("content");

        Map usage = (Map) response.get("usage");

        Number input = (Number) usage.get("prompt_tokens");
        Number output = (Number) usage.get("completion_tokens");
        Number total = (Number) usage.get("total_tokens");
        Map promptDetails = (Map) usage.get("prompt_tokens_details");
        Number cached = promptDetails == null ? null : (Number) promptDetails.get("cached_tokens");
        return AiResponse.builder()
                .content(content)
                .model((String) response.get("model"))
                .openaiRequestId((String) response.get("id"))
                .inputTokens(input == null ? 0 : input.intValue())
                .outputTokens(output == null ? 0 : output.intValue())
                .totalTokens(total == null ? (input == null ? 0 : input.intValue()) + (output == null ? 0 : output.intValue()) : total.intValue())
                .cachedInputTokens(cached == null ? 0 : cached.intValue())
                .build();
    }
}
