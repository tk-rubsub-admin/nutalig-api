package com.nutalig.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.constant.ErrorCode;
import com.nutalig.constant.TransportProvider;
import com.nutalig.constant.TransportVehicleType;
import com.nutalig.dto.UnitValueDto;
import com.nutalig.dto.VehicleDto;
import com.nutalig.entity.TransportConfigurationEntity;
import com.nutalig.exception.InvalidRequestException;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Comparator;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@Service
@RequiredArgsConstructor
public class LalamoveService {

    private final static String DEFAULT_LOCODE = "";

    private final TransportSecretCryptoService crypto;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public TransportTestResult testConnection(TransportConfigurationEntity configuration) {
        String market = requiredMarket(configuration);
        URI uri = citiesUri(configuration);
        ResponseEntity<String> response = restClient.method(HttpMethod.GET)
                .uri(uri)
                .headers(headers -> addAuthenticationHeaders(headers, configuration, market, uri))
                .retrieve()
                .toEntity(String.class);
        return response.getStatusCode().is2xxSuccessful()
                ? new TransportTestResult(true, null)
                : new TransportTestResult(false, "Lalamove returned HTTP " + response.getStatusCode().value());
    }

    public List<VehicleDto> getVehicles(TransportConfigurationEntity configuration)
            throws InvalidRequestException {
        String market = requiredMarket(configuration);
        String locode = requiredLocode(configuration);
        URI uri = citiesUri(configuration);
        JsonNode response = restClient.method(HttpMethod.GET)
                .uri(uri)
                .headers(headers -> addAuthenticationHeaders(headers, configuration, market, uri))
                .retrieve()
                .body(JsonNode.class);

        Map<String, VehicleDto> vehicles = new LinkedHashMap<>();
        JsonNode cities = response == null ? null : response.path("data");
        if (cities != null && cities.isArray()) {
            for (JsonNode city : cities) {
                if (!locode.equalsIgnoreCase(StringUtils.trimToEmpty(text(city, "locode")))) continue;
                JsonNode services = city.path("services");
                if (!services.isArray()) continue;
                for (JsonNode service : services) {
                    String mappingId = text(service, "key");
                    if (StringUtils.isBlank(mappingId)) continue;

                    VehicleDto vehicle = new VehicleDto();
                    vehicle.setProvider(TransportProvider.LALAMOVE);
                    vehicle.setMappingId(mappingId);
                    vehicle.setName(mappingId);
                    vehicle.setNormalizedType(TransportVehicleType.from(
                            TransportProvider.LALAMOVE,
                            mappingId
                    ));
                    JsonNode dimensions = service.path("dimensions");
                    vehicle.setLength(toUnitValue(dimensions.path("length")));
                    vehicle.setHeight(toUnitValue(dimensions.path("height")));
                    vehicle.setWidth(toUnitValue(dimensions.path("width")));
                    vehicle.setLoad(toUnitValue(service.path("load")));
                    vehicles.putIfAbsent(mappingId, vehicle);
                }
            }
        }
        return vehicles.values().stream()
                .sorted(Comparator
                        .comparing(this::loadValue, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(VehicleDto::getMappingId, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)))
                .toList();
    }

    private BigDecimal loadValue(VehicleDto vehicle) {
        if (vehicle == null || vehicle.getLoad() == null || StringUtils.isBlank(vehicle.getLoad().getValue())) {
            return null;
        }
        try {
            return new BigDecimal(vehicle.getLoad().getValue().trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private void addAuthenticationHeaders(
            HttpHeaders headers,
            TransportConfigurationEntity configuration,
            String market,
            URI uri
    ) {
        String apiKey = requiredSecret(configuration.getEncryptedApiKey(), "API Key");
        String apiSecret = requiredSecret(configuration.getEncryptedApiSecret(), "API Secret");
        long timestamp = Instant.now().toEpochMilli();
        String rawSignature = timestamp + "\r\nGET\r\n"
                + StringUtils.defaultIfBlank(uri.getRawPath(), "/") + "\r\n\r\n";
        String signature = hmacSha256Hex(rawSignature, apiSecret);
        headers.set(HttpHeaders.AUTHORIZATION, "hmac " + apiKey + ":" + timestamp + ":" + signature);
        headers.set("Market", market);
        headers.set("Request-ID", UUID.randomUUID().toString());
    }

    private URI citiesUri(TransportConfigurationEntity configuration) {
        return URI.create(StringUtils.removeEnd(configuration.getBaseUrl().trim(), "/") + "/cities");
    }

    private String requiredMarket(TransportConfigurationEntity configuration) {
        String market = StringUtils.trimToNull(configuration.getMarket());
        if (market == null) throw new IllegalStateException("Market is required.");
        return market;
    }

    private String requiredLocode(TransportConfigurationEntity configuration)
            throws InvalidRequestException {
        String settingsJson = StringUtils.trimToNull(configuration.getSettingsJson());
        if (settingsJson == null) {
            throw new InvalidRequestException(
                    ErrorCode.TRANSPORT.LOCODE_REQUIRED.getCode(),
                    "Lalamove settingsJson.locode is required."
            );
        }
        try {
            JsonNode settings = objectMapper.readTree(settingsJson);
            String locode = settings == null || !settings.isObject()
                    ? null
                    : StringUtils.trimToNull(text(settings, "locode"));
            if (locode == null) {
                throw new InvalidRequestException(
                        ErrorCode.TRANSPORT.LOCODE_REQUIRED.getCode(),
                        "Lalamove settingsJson.locode is required."
                );
            }
            return locode;
        } catch (JsonProcessingException exception) {
            throw new InvalidRequestException(
                    ErrorCode.TRANSPORT.LOCODE_REQUIRED.getCode(),
                    "Lalamove settingsJson must be valid JSON with a locode."
            );
        }
    }

    private String requiredSecret(String encryptedSecret, String name) {
        if (StringUtils.isBlank(encryptedSecret)) throw new IllegalStateException(name + " is not configured.");
        String secret = crypto.decrypt(encryptedSecret);
        if (StringUtils.isBlank(secret)) throw new IllegalStateException(name + " is not configured.");
        return secret;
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
            throw new IllegalStateException("Unable to create Lalamove request signature.", exception);
        }
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private UnitValueDto toUnitValue(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull() || node.isEmpty()) return null;
        UnitValueDto value = new UnitValueDto();
        JsonNode rawValue = node.get("value");
        value.setValue(rawValue == null || rawValue.isNull() ? null : rawValue.asText());
        JsonNode unit = node.get("unit");
        value.setUnit(unit == null || unit.isNull() ? null : unit.asText());
        return value.getValue() == null && value.getUnit() == null ? null : value;
    }

}
