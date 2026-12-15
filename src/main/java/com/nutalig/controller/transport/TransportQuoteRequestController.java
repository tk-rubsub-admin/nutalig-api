package com.nutalig.controller.transport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.nutalig.constant.ResponseStatus;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.transport.request.CreateTransportQuoteRequestBookingRequest;
import com.nutalig.controller.transport.request.CreateTransportQuoteRequestRequest;
import com.nutalig.controller.transport.request.SelectTransportQuoteRequest;
import com.nutalig.dto.TransportBookingDto;
import com.nutalig.dto.TransportQuoteRequestDto;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.TransportQuoteRequestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/transport/quote-requests")
public class TransportQuoteRequestController {
    private final TransportQuoteRequestService service;

    @PostMapping
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_VIEW', 'PERM_CONTAINER_EDIT', 'PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<TransportQuoteRequestDto> create(
            @Valid @RequestBody CreateTransportQuoteRequestRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException, JsonProcessingException {
        return new GeneralResponse<>(ResponseStatus.SUCCESS, service.create(request, userId));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_VIEW', 'PERM_PURCHASE_ORDER_VIEW', 'PERM_PURCHASE_ORDER_RECEIVE_VIEW')")
    public GeneralResponse<TransportQuoteRequestDto> get(@PathVariable Long id)
            throws DataNotFoundException {
        return new GeneralResponse<>(ResponseStatus.SUCCESS, service.get(id));
    }

    @PostMapping("/{id}/select")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_EDIT', 'PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<TransportQuoteRequestDto> select(
            @PathVariable Long id,
            @Valid @RequestBody SelectTransportQuoteRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(ResponseStatus.SUCCESS, service.select(id, request, userId));
    }

    @PostMapping("/{id}/bookings")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_EDIT', 'PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<TransportBookingDto> book(
            @PathVariable Long id,
            @Valid @RequestBody CreateTransportQuoteRequestBookingRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(ResponseStatus.SUCCESS, service.book(id, request, userId));
    }
}
