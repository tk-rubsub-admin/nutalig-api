package com.nutalig.controller.transport;

import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.transport.request.CreateTransportConfigurationRequest;
import com.nutalig.controller.transport.request.UpdateTransportConfigurationRequest;
import com.nutalig.dto.TransportConfigurationDto;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.TransportConfigurationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/transport/configurations")
public class TransportConfigurationController {
    private final TransportConfigurationService service;

    @GetMapping
    @PreAuthorize("hasAuthority('PERM_TRANSPORT_CONFIG_VIEW')")
    public GeneralResponse<List<TransportConfigurationDto>> list() {
        return new GeneralResponse<>(SUCCESS, service.list());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_TRANSPORT_CONFIG_VIEW')")
    public GeneralResponse<TransportConfigurationDto> get(@PathVariable Long id)
            throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PERM_TRANSPORT_CONFIG_CREATE')")
    public GeneralResponse<TransportConfigurationDto> create(
            @Valid @RequestBody CreateTransportConfigurationRequest request,
            @RequestHeader("userId") String userId
    ) throws InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, service.create(request, userId));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_TRANSPORT_CONFIG_EDIT')")
    public GeneralResponse<TransportConfigurationDto> update(
            @PathVariable Long id,
            @Valid @RequestBody UpdateTransportConfigurationRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, service.update(id, request, userId));
    }

    @PostMapping("/{id}/test")
    @PreAuthorize("hasAuthority('PERM_TRANSPORT_CONFIG_EDIT')")
    public GeneralResponse<TransportConfigurationDto> testConnection(
            @PathVariable Long id,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, service.testConnection(id, userId));
    }
}
