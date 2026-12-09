package com.nutalig.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.constant.TransportProvider;
import com.nutalig.controller.transport.request.CreateTransportConfigurationRequest;
import com.nutalig.controller.transport.request.UpdateTransportConfigurationRequest;
import com.nutalig.dto.TransportConfigurationDto;
import com.nutalig.entity.TransportConfigurationEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.TransportConfigurationRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.transaction.annotation.Transactional;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@Service
@RequiredArgsConstructor
public class TransportConfigurationService {
    private final TransportConfigurationRepository repository;
    private final TransportSecretCryptoService crypto;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Transactional(readOnly = true)
    public List<TransportConfigurationDto> list() {
        return repository.findAllByOrderByProviderAscAccountCodeAsc().stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public TransportConfigurationDto get(Long id) throws DataNotFoundException {
        return toDto(find(id));
    }

    @Transactional
    public TransportConfigurationDto create(CreateTransportConfigurationRequest request, String userId)
            throws InvalidRequestException {
        validateScope(request.getProvider(), request.getAccountCode());
        if (repository.findByProviderAndAccountCode(request.getProvider(), request.getAccountCode().trim()).isPresent()) {
            throw new InvalidRequestException("Transport provider configuration already exists.");
        }
        TransportConfigurationEntity entity = new TransportConfigurationEntity();
        entity.setProvider(request.getProvider());
        entity.setAccountCode(request.getAccountCode().trim());
        entity.setEnabled(Boolean.TRUE.equals(request.getEnabled()));
        entity.setBaseUrl(request.getBaseUrl().trim());
        entity.setMarket(StringUtils.trimToNull(request.getMarket()));
        if (request.getSettingsJson() != null) {
            entity.setSettingsJson(normalizeSettingsJson(request.getSettingsJson()));
        }
        entity.setEncryptedApiKey(crypto.encrypt(request.getApiKey()));
        entity.setEncryptedApiSecret(crypto.encrypt(request.getApiSecret()));
        entity.setEncryptedWebhookSecret(crypto.encrypt(request.getWebhookSecret()));
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        return toDto(repository.save(entity));
    }

    @Transactional
    public TransportConfigurationDto testConnection(Long id, String userId)
            throws DataNotFoundException {
        TransportConfigurationEntity entity = find(id);
        try {
            TestResponse response = switch (entity.getProvider()) {
                case LALAMOVE -> testLalamove(entity);
                case DELIVEREE -> testDeliveree(entity);
            };
            entity.setLastTestedAt(java.time.ZonedDateTime.now());
            entity.setLastTestStatus(response.success() ? "SUCCESS" : "FAILED");
            entity.setLastTestError(response.success() ? null : response.message());
        } catch (Exception exception) {
            entity.setLastTestedAt(java.time.ZonedDateTime.now());
            entity.setLastTestStatus("FAILED");
            entity.setLastTestError(safeErrorMessage(exception));
        }
        entity.setUpdatedBy(userId);
        return toDto(repository.save(entity));
    }

    private TestResponse testLalamove(TransportConfigurationEntity entity) {
        String apiKey = requiredSecret(entity.getEncryptedApiKey(), "API Key");
        String apiSecret = requiredSecret(entity.getEncryptedApiSecret(), "API Secret");
        String market = StringUtils.trimToNull(entity.getMarket());
        if (market == null) return new TestResponse(false, "Market is required.");

        URI uri = URI.create(withoutTrailingSlash(entity.getBaseUrl()) + "/cities");
        String path = StringUtils.defaultIfBlank(uri.getRawPath(), "/");
        long timestamp = Instant.now().toEpochMilli();
        String rawSignature = timestamp + "\r\nGET\r\n" + path + "\r\n\r\n";
        String signature = hmacSha256Hex(rawSignature, apiSecret);
        String authorization = "hmac " + apiKey + ":" + timestamp + ":" + signature;

        ResponseEntity<String> response = restClient.method(HttpMethod.GET)
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .header("Market", market)
                .header("Request-ID", UUID.randomUUID().toString())
                .retrieve()
                .toEntity(String.class);
        return response.getStatusCode().is2xxSuccessful()
                ? new TestResponse(true, null)
                : new TestResponse(false, "Lalamove returned HTTP " + response.getStatusCode().value());
    }

    private TestResponse testDeliveree(TransportConfigurationEntity entity) {
        String apiKey = requiredSecret(entity.getEncryptedApiKey(), "API Key");
        URI uri = URI.create(entity.getBaseUrl().trim());
        ResponseEntity<String> response = restClient.method(HttpMethod.GET)
                .uri(uri)
                .header("X-API-Key", apiKey)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .retrieve()
                .toEntity(String.class);
        return response.getStatusCode().is2xxSuccessful()
                ? new TestResponse(true, null)
                : new TestResponse(false, "Deliveree returned HTTP " + response.getStatusCode().value());
    }

    private String requiredSecret(String encryptedSecret, String name) {
        if (StringUtils.isBlank(encryptedSecret)) throw new IllegalStateException(name + " is not configured.");
        String secret = crypto.decrypt(encryptedSecret);
        if (StringUtils.isBlank(secret)) throw new IllegalStateException(name + " is not configured.");
        return secret;
    }

    private String normalizeSettingsJson(String settingsJson) throws InvalidRequestException {
        String value = StringUtils.trimToNull(settingsJson);
        if (value == null) return null;
        try {
            objectMapper.readTree(value);
            return value;
        } catch (JsonProcessingException exception) {
            throw new InvalidRequestException("settingsJson must be valid JSON.");
        }
    }

    private String hmacSha256Hex(String value, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            StringBuilder result = new StringBuilder();
            for (byte item : mac.doFinal(value.getBytes(StandardCharsets.UTF_8))) {
                result.append(String.format("%02x", item));
            }
            return result.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to create transport request signature.", exception);
        }
    }

    private String withoutTrailingSlash(String value) {
        return StringUtils.removeEnd(value.trim(), "/");
    }

    private String safeErrorMessage(Exception exception) {
        String message = exception instanceof RestClientException
                ? "Unable to connect to transport provider."
                : StringUtils.defaultIfBlank(exception.getMessage(), "Transport connection test failed.");
        return StringUtils.abbreviate(message, 1000);
    }

    private record TestResponse(boolean success, String message) {}

    @Transactional
    public TransportConfigurationDto update(Long id, UpdateTransportConfigurationRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        TransportConfigurationEntity entity = find(id);
        validateScope(entity.getProvider(), request.getAccountCode());
        var duplicate = repository.findByProviderAndAccountCode(entity.getProvider(), request.getAccountCode().trim());
        if (duplicate.isPresent() && !duplicate.get().getId().equals(id)) {
            throw new InvalidRequestException("Transport provider configuration already exists.");
        }
        entity.setAccountCode(request.getAccountCode().trim());
        entity.setEnabled(request.getEnabled() == null ? entity.getEnabled() : request.getEnabled());
        entity.setBaseUrl(request.getBaseUrl().trim());
        entity.setMarket(StringUtils.trimToNull(request.getMarket()));
        if (request.getSettingsJson() != null) {
            entity.setSettingsJson(normalizeSettingsJson(request.getSettingsJson()));
        }
        if (Boolean.TRUE.equals(request.getClearApiKey())) entity.setEncryptedApiKey(null);
        else if (StringUtils.isNotBlank(request.getApiKey())) entity.setEncryptedApiKey(crypto.encrypt(request.getApiKey()));
        if (Boolean.TRUE.equals(request.getClearApiSecret())) entity.setEncryptedApiSecret(null);
        else if (StringUtils.isNotBlank(request.getApiSecret())) entity.setEncryptedApiSecret(crypto.encrypt(request.getApiSecret()));
        if (Boolean.TRUE.equals(request.getClearWebhookSecret())) entity.setEncryptedWebhookSecret(null);
        else if (StringUtils.isNotBlank(request.getWebhookSecret())) entity.setEncryptedWebhookSecret(crypto.encrypt(request.getWebhookSecret()));
        entity.setUpdatedBy(userId);
        return toDto(repository.save(entity));
    }

    private void validateScope(TransportProvider provider, String accountCode) throws InvalidRequestException {
        if (provider == null || StringUtils.isBlank(accountCode)) {
            throw new InvalidRequestException("provider and accountCode are required.");
        }
    }

    private TransportConfigurationEntity find(Long id) throws DataNotFoundException {
        return repository.findById(id).orElseThrow(() -> new DataNotFoundException("Transport provider configuration not found."));
    }

    private TransportConfigurationDto toDto(TransportConfigurationEntity entity) {
        TransportConfigurationDto dto = new TransportConfigurationDto();
        dto.setId(entity.getId()); dto.setProvider(entity.getProvider()); dto.setAccountCode(entity.getAccountCode());
        dto.setEnabled(entity.getEnabled()); dto.setBaseUrl(entity.getBaseUrl());
        dto.setMarket(entity.getMarket()); dto.setSettingsJson(entity.getSettingsJson());
        dto.setApiKeyConfigured(StringUtils.isNotBlank(entity.getEncryptedApiKey()));
        dto.setApiSecretConfigured(StringUtils.isNotBlank(entity.getEncryptedApiSecret()));
        dto.setWebhookSecretConfigured(StringUtils.isNotBlank(entity.getEncryptedWebhookSecret()));
        dto.setLastTestedAt(entity.getLastTestedAt()); dto.setLastTestStatus(entity.getLastTestStatus());
        dto.setLastTestError(entity.getLastTestError()); dto.setCreatedBy(entity.getCreatedBy());
        dto.setUpdatedBy(entity.getUpdatedBy()); dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }
}
