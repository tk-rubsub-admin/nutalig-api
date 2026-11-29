package com.nutalig.controller.transport;

import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.transport.request.CreateTransportBookingRequest;
import com.nutalig.controller.transport.request.RequestTransportQuoteRequest;
import com.nutalig.dto.TransportBookingDto;
import com.nutalig.dto.TransportQuoteDto;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.TransportBookingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/purchase-orders/deliveries")
public class TransportBookingController {
    private final TransportBookingService transportBookingService;

    @PostMapping("/{deliveryId}/transport/quotes")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_VIEW', 'PERM_CONTAINER_EDIT', 'PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<TransportQuoteDto> requestQuote(
            @PathVariable Long deliveryId,
            @Valid @RequestBody RequestTransportQuoteRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, transportBookingService.requestQuote(deliveryId, request, userId));
    }

    @GetMapping("/{deliveryId}/transport/quotes")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_VIEW', 'PERM_PURCHASE_ORDER_VIEW', 'PERM_PURCHASE_ORDER_RECEIVE_VIEW')")
    public GeneralResponse<List<TransportQuoteDto>> getQuotes(@PathVariable Long deliveryId)
            throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, transportBookingService.getQuotes(deliveryId));
    }

    @PostMapping("/{deliveryId}/transport/bookings")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_EDIT', 'PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<TransportBookingDto> createBooking(
            @PathVariable Long deliveryId,
            @Valid @RequestBody CreateTransportBookingRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, transportBookingService.createBooking(deliveryId, request, userId));
    }

    @GetMapping("/{deliveryId}/transport/bookings")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_VIEW', 'PERM_PURCHASE_ORDER_VIEW', 'PERM_PURCHASE_ORDER_RECEIVE_VIEW')")
    public GeneralResponse<List<TransportBookingDto>> getBookings(@PathVariable Long deliveryId)
            throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, transportBookingService.getBookings(deliveryId));
    }

    @PostMapping("/{deliveryId}/transport/bookings/{bookingId}/cancel")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_EDIT', 'PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<TransportBookingDto> cancelBooking(
            @PathVariable Long deliveryId,
            @PathVariable Long bookingId,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS,
                transportBookingService.cancelBooking(deliveryId, bookingId, userId));
    }

    @PostMapping("/{deliveryId}/transport/bookings/{bookingId}/sync")
    @PreAuthorize("hasAnyAuthority('PERM_CONTAINER_VIEW', 'PERM_CONTAINER_EDIT')")
    public GeneralResponse<TransportBookingDto> syncBooking(
            @PathVariable Long deliveryId,
            @PathVariable Long bookingId,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS,
                transportBookingService.syncBooking(deliveryId, bookingId, userId));
    }
}
