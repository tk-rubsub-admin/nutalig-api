package com.nutalig.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.constant.ErrorCode;
import com.nutalig.constant.TransportProvider;
import com.nutalig.controller.transport.request.CreateTransportConfigurationRequest;
import com.nutalig.controller.transport.request.UpdateTransportConfigurationRequest;
import com.nutalig.dto.TransportConfigurationDto;
import com.nutalig.dto.VehicleDto;
import com.nutalig.entity.TransportConfigurationEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.TransportConfigurationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.time.ZonedDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TransportConfigurationService {
    private static final String DEFAULT_LALAMOVE_LOCODE = "TH BKK";

    private final TransportConfigurationRepository repository;
    private final TransportSecretCryptoService crypto;
    private final ObjectMapper objectMapper;
    private final LalamoveService lalamoveService;
    private final DelivereeService delivereeService;

    @Transactional(readOnly = true)
    public List<TransportConfigurationDto> list() {
        log.info("Get list of transport configuration");
        return repository.findAllByOrderByProviderAscAccountCodeAsc().stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public TransportConfigurationDto get(Long id) throws DataNotFoundException {
        log.info("Get transport configuration of {}", id);
        return toDto(find(id));
    }

    @Transactional(readOnly = true)
    public TransportConfigurationEntity getAvailableConfiguration(Long id)
            throws DataNotFoundException, InvalidRequestException {
        TransportConfigurationEntity entity = find(id);
        if (!Boolean.TRUE.equals(entity.getEnabled())) {
            throw new InvalidRequestException(ErrorCode.TRANSPORT.CONFIG_DISABLED.getCode(), "Transport configuration is disabled.");
        }
        if (!"SUCCESS".equals(entity.getLastTestStatus())) {
            throw new InvalidRequestException(ErrorCode.TRANSPORT.CONNECTION_FAILED.getCode(), "Transport configuration has not passed the connection test.");
        }
        return entity;
    }

    @Transactional(readOnly = true)
    public List<VehicleDto> getVehicle(Long id) throws DataNotFoundException, InvalidRequestException {
        log.info("Get transport vehicle of {}", id);
        TransportConfigurationEntity entity = getAvailableConfiguration(id);
        return entity.getProvider() == TransportProvider.LALAMOVE
                ? lalamoveService.getVehicles(entity)
                : delivereeService.getVehicles(entity);
    }

    @Transactional
    public TransportConfigurationDto create(CreateTransportConfigurationRequest request, String userId)
            throws InvalidRequestException, JsonProcessingException {
        log.info("Create transport configuration with request {}", objectMapper.writeValueAsString(request));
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
            entity.setSettingsJson(normalizeSettingsJson(request.getSettingsJson(), request.getProvider()));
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
        log.info("Test transport configuration of {}", id);
        TransportConfigurationEntity entity = find(id);
        try {
            TransportTestResult response = entity.getProvider() == TransportProvider.LALAMOVE
                    ? lalamoveService.testConnection(entity)
                    : delivereeService.testConnection(entity);
            entity.setLastTestedAt(ZonedDateTime.now());
            entity.setLastTestStatus(response.success() ? "SUCCESS" : "FAILED");
            entity.setLastTestError(response.success() ? null : response.message());
        } catch (Exception exception) {
            entity.setLastTestedAt(ZonedDateTime.now());
            entity.setLastTestStatus("FAILED");
            entity.setLastTestError(safeErrorMessage(exception));
        }
        entity.setUpdatedBy(userId);
        return toDto(repository.save(entity));
    }

    @Transactional
    public TransportConfigurationDto update(Long id, UpdateTransportConfigurationRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException, JsonProcessingException {
        log.info("Update transport configuration {} with request {}", id, objectMapper.writeValueAsString(request));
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
            entity.setSettingsJson(normalizeSettingsJson(request.getSettingsJson(), entity.getProvider()));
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

    private String normalizeSettingsJson(String settingsJson, TransportProvider provider) throws InvalidRequestException {
        String value = StringUtils.trimToNull(settingsJson);
        if (value == null) {
            return provider == TransportProvider.LALAMOVE
                    ? "{\"locode\":\"" + DEFAULT_LALAMOVE_LOCODE + "\"}"
                    : null;
        }
        try {
            objectMapper.readTree(value);
            return value;
        } catch (JsonProcessingException exception) {
            throw new InvalidRequestException("settingsJson must be valid JSON.");
        }
    }

    private String safeErrorMessage(Exception exception) {
        String message = exception instanceof RestClientException
                ? "Unable to connect to transport provider."
                : StringUtils.defaultIfBlank(exception.getMessage(), "Transport connection test failed.");
        return StringUtils.abbreviate(message, 1000);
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
        dto.setId(entity.getId());
        dto.setProvider(entity.getProvider());
        dto.setAccountCode(entity.getAccountCode());
        dto.setEnabled(entity.getEnabled());
        dto.setBaseUrl(entity.getBaseUrl());
        dto.setMarket(entity.getMarket());
        dto.setSettingsJson(entity.getSettingsJson());
        dto.setApiKeyConfigured(StringUtils.isNotBlank(entity.getEncryptedApiKey()));
        dto.setApiSecretConfigured(StringUtils.isNotBlank(entity.getEncryptedApiSecret()));
        dto.setWebhookSecretConfigured(StringUtils.isNotBlank(entity.getEncryptedWebhookSecret()));
        dto.setLastTestedAt(entity.getLastTestedAt());
        dto.setLastTestStatus(entity.getLastTestStatus());
        dto.setLastTestError(entity.getLastTestError());
        dto.setCreatedBy(entity.getCreatedBy());
        dto.setUpdatedBy(entity.getUpdatedBy());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }
}
