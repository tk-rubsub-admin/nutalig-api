package com.nutalig.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.constant.TransportProvider;
import com.nutalig.constant.TransportVehicleType;
import com.nutalig.dto.UnitValueDto;
import com.nutalig.dto.VehicleDto;
import com.nutalig.entity.TransportConfigurationEntity;
import com.nutalig.exception.InvalidRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class DelivereeService {
    private final TransportSecretCryptoService crypto;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public TransportTestResult testConnection(TransportConfigurationEntity configuration) {
        String apiKey = requiredSecret(configuration.getEncryptedApiKey(), "API Key");
        URI uri = URI.create(configuration.getBaseUrl().trim() + "/customers/user_profile");
        log.info("Test Deliveree connection with url {}", uri);
        ResponseEntity<String> response = restClient.method(HttpMethod.POST)
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, apiKey)
                .retrieve()
                .toEntity(String.class);
        return response.getStatusCode().is2xxSuccessful()
                ? new TransportTestResult(true, null)
                : new TransportTestResult(false, "Deliveree returned HTTP " + response.getStatusCode().value());
    }

    public List<VehicleDto> getVehicles(TransportConfigurationEntity configuration)
            throws InvalidRequestException {
        String apiKey = requiredSecret(configuration.getEncryptedApiKey(), "API Key");
        URI uri = URI.create(StringUtils.removeEnd(configuration.getBaseUrl().trim(), "/") + "/vehicle_types");
        JsonNode response = restClient.method(HttpMethod.GET)
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, apiKey)
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                .retrieve()
                .body(JsonNode.class);
        JsonNode values = response != null && response.isArray()
                ? response : firstArray(response, "data", "vehicle_types", "vehicleTypes");
        List<VehicleDto> vehicles = new ArrayList<>();
        if (values != null) {
            for (JsonNode value : values) {
                String id = firstText(value, "id", "vehicle_type_id", "vehicleTypeId", "code");
                if (StringUtils.isBlank(id)) continue;
                String name = StringUtils.defaultIfBlank(
                        firstText(value, "name", "display_name", "displayName", "label"), id);
                VehicleDto vehicle = new VehicleDto();
                vehicle.setProvider(TransportProvider.DELIVEREE);
                vehicle.setMappingId(id);
                vehicle.setName(name);
                vehicle.setNormalizedType(TransportVehicleType.from(TransportProvider.DELIVEREE, name));
                vehicle.setLength(unit(value, "length", "cargo_length", "cargoLength", "cargo_dimensions.length", "cm"));
                vehicle.setWidth(unit(value, "width", "cargo_width", "cargoWidth", "cargo_dimensions.width", "cm"));
                vehicle.setHeight(unit(value, "height", "cargo_height", "cargoHeight", "cargo_dimensions.height", "cm"));
                vehicle.setLoad(unit(value, "weight", "max_weight", "maxWeight", "cargo_weight", "kg"));
                vehicles.add(vehicle);
            }
        }
        return vehicles.stream().sorted(Comparator.comparing(VehicleDto::getName,
                Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))).toList();
    }

    private JsonNode firstArray(JsonNode node, String... fields) {
        if (node == null) return null;
        for (String field : fields) {
            JsonNode value = node.path(field);
            if (value.isArray()) return value;
        }
        return null;
    }

    private String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node;
            for (String part : field.split("\\.")) value = value == null ? null : value.path(part);
            if (value != null && !value.isMissingNode() && !value.isNull()
                    && StringUtils.isNotBlank(value.asText())) return value.asText();
        }
        return null;
    }

    private UnitValueDto unit(JsonNode node, String first, String second, String third,
                              String nested, String defaultUnit) {
        String value = firstText(node, first, second, third, nested);
        if (StringUtils.isBlank(value)) return null;
        UnitValueDto result = new UnitValueDto();
        result.setValue(value);
        result.setUnit(defaultUnit);
        return result;
    }

    private String requiredSecret(String encryptedSecret, String name) {
        if (StringUtils.isBlank(encryptedSecret)) throw new IllegalStateException(name + " is not configured.");
        String secret = crypto.decrypt(encryptedSecret);
        if (StringUtils.isBlank(secret)) throw new IllegalStateException(name + " is not configured.");
        return secret;
    }
}
