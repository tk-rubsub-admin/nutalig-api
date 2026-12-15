package com.nutalig.service;

import com.nutalig.constant.TransportDeliveryStatus;
import com.nutalig.controller.transport.request.CreateTransportBookingRequest;
import com.nutalig.controller.transport.request.RequestTransportQuoteRequest;
import com.nutalig.dto.TransportBookingDto;
import com.nutalig.dto.TransportQuoteDto;
import com.nutalig.entity.PurchaseOrderDeliveryEntity;
import com.nutalig.entity.TransportBookingEntity;
import com.nutalig.entity.TransportQuoteEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.PurchaseOrderDeliveryRepository;
import com.nutalig.repository.TransportBookingRepository;
import com.nutalig.repository.TransportQuoteRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class TransportBookingService {
    private final PurchaseOrderDeliveryRepository deliveryRepository;
    private final TransportQuoteRepository quoteRepository;
    private final TransportBookingRepository bookingRepository;

    @Transactional
    public TransportQuoteDto requestQuote(Long deliveryId, RequestTransportQuoteRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        if (request == null || request.getProvider() == null) {
            throw new InvalidRequestException("provider is required.");
        }
        PurchaseOrderDeliveryEntity delivery = findDelivery(deliveryId);
        TransportQuoteEntity quote = new TransportQuoteEntity();
        quote.setDelivery(delivery);
        quote.setProvider(request.getProvider());
        quote.setStatus(TransportDeliveryStatus.QUOTE_REQUESTED);
        quote.setVehicleType(request.getVehicleType());
        quote.setPickupAddress(request.getPickupAddress());
        quote.setDropoffAddress(request.getDropoffAddress());
        quote.setRequestPayload(request.getRequestPayload());
        quote.setCreatedBy(userId);
        return toDto(quoteRepository.save(quote));
    }

    @Transactional(readOnly = true)
    public List<TransportQuoteDto> getQuotes(Long deliveryId) throws DataNotFoundException {
        findDelivery(deliveryId);
        return quoteRepository.findByDelivery_IdOrderByCreatedDateDesc(deliveryId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public TransportBookingDto createBooking(Long deliveryId, CreateTransportBookingRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        if (request == null || request.getQuoteId() == null) {
            throw new InvalidRequestException("quoteId is required.");
        }
        if (StringUtils.isBlank(request.getIdempotencyKey())) {
            throw new InvalidRequestException("idempotencyKey is required.");
        }
        PurchaseOrderDeliveryEntity delivery = findDelivery(deliveryId);
        TransportQuoteEntity quote = quoteRepository.findById(request.getQuoteId())
                .orElseThrow(() -> new DataNotFoundException("Transport quote not found."));
        if (!Objects.equals(quote.getDelivery().getId(), deliveryId)) {
            throw new InvalidRequestException("Transport quote does not belong to this delivery.");
        }
        var existing = bookingRepository.findByIdempotencyKey(request.getIdempotencyKey());
        if (existing.isPresent()) {
            if (!Objects.equals(existing.get().getDelivery().getId(), deliveryId)) {
                throw new InvalidRequestException("idempotencyKey is already used by another delivery.");
            }
            return toDto(existing.get());
        }
        TransportBookingEntity booking = new TransportBookingEntity();
        booking.setDelivery(delivery);
        booking.setQuote(quote);
        booking.setProvider(quote.getProvider());
        booking.setProviderQuoteId(quote.getProviderQuoteId());
        booking.setStatus(TransportDeliveryStatus.BOOKING_PENDING);
        booking.setVehicleType(quote.getVehicleType());
        booking.setPickupAddress(quote.getPickupAddress());
        booking.setDropoffAddress(quote.getDropoffAddress());
        booking.setQuotedAmount(quote.getQuotedAmount());
        booking.setCurrency(quote.getCurrency());
        booking.setEstimatedPickupAt(quote.getEstimatedPickupAt());
        booking.setEstimatedDeliveryAt(quote.getEstimatedDeliveryAt());
        booking.setIdempotencyKey(request.getIdempotencyKey());
        booking.setRequestPayload(request.getRequestPayload());
        booking.setCreatedBy(userId);
        return toDto(bookingRepository.save(booking));
    }

    @Transactional(readOnly = true)
    public List<TransportBookingDto> getBookings(Long deliveryId) throws DataNotFoundException {
        findDelivery(deliveryId);
        return bookingRepository.findByDelivery_IdOrderByCreatedDateDesc(deliveryId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public TransportBookingDto cancelBooking(Long deliveryId, Long bookingId, String userId)
            throws DataNotFoundException, InvalidRequestException {
        TransportBookingEntity booking = findBooking(deliveryId, bookingId);
        if (booking.getStatus() == TransportDeliveryStatus.CANCELLED) return toDto(booking);
        if (booking.getStatus() == TransportDeliveryStatus.DELIVERED) {
            throw new InvalidRequestException("Delivered transport booking cannot be cancelled.");
        }
        booking.setStatus(TransportDeliveryStatus.CANCELLED);
        booking.setUpdatedBy(userId);
        return toDto(bookingRepository.save(booking));
    }

    @Transactional
    public TransportBookingDto syncBooking(Long deliveryId, Long bookingId, String userId)
            throws DataNotFoundException, InvalidRequestException {
        TransportBookingEntity booking = findBooking(deliveryId, bookingId);
        booking.setUpdatedBy(userId);
        return toDto(bookingRepository.save(booking));
    }

    private PurchaseOrderDeliveryEntity findDelivery(Long deliveryId) throws DataNotFoundException {
        return deliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery not found."));
    }

    private TransportBookingEntity findBooking(Long deliveryId, Long bookingId)
            throws DataNotFoundException, InvalidRequestException {
        TransportBookingEntity booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new DataNotFoundException("Transport booking not found."));
        if (!Objects.equals(booking.getDelivery().getId(), deliveryId)) {
            throw new InvalidRequestException("Transport booking does not belong to this delivery.");
        }
        return booking;
    }

    private TransportQuoteDto toDto(TransportQuoteEntity entity) {
        TransportQuoteDto dto = new TransportQuoteDto();
        dto.setId(entity.getId());
        dto.setQuoteRequestId(entity.getQuoteRequest() == null ? null : entity.getQuoteRequest().getId());
        dto.setTransportConfigurationId(entity.getTransportConfiguration() == null ? null : entity.getTransportConfiguration().getId());
        dto.setDeliveryId(entity.getDelivery().getId());
        dto.setProvider(entity.getProvider());
        dto.setProviderQuoteId(entity.getProviderQuoteId());
        dto.setStatus(entity.getStatus());
        dto.setVehicleType(entity.getVehicleType());
        dto.setPickupAddress(entity.getPickupAddress());
        dto.setDropoffAddress(entity.getDropoffAddress());
        dto.setQuotedAmount(entity.getQuotedAmount());
        dto.setCurrency(entity.getCurrency());
        dto.setEstimatedPickupAt(entity.getEstimatedPickupAt());
        dto.setEstimatedDeliveryAt(entity.getEstimatedDeliveryAt());
        dto.setExpiresAt(entity.getExpiresAt());
        dto.setCreatedDate(entity.getCreatedDate());
        return dto;
    }

    private TransportBookingDto toDto(TransportBookingEntity entity) {
        TransportBookingDto dto = new TransportBookingDto();
        dto.setId(entity.getId());
        dto.setQuoteRequestId(entity.getQuoteRequest() == null ? null : entity.getQuoteRequest().getId());
        dto.setTransportConfigurationId(entity.getTransportConfiguration() == null ? null : entity.getTransportConfiguration().getId());
        dto.setDeliveryId(entity.getDelivery().getId());
        dto.setQuoteId(entity.getQuote() == null ? null : entity.getQuote().getId());
        dto.setProvider(entity.getProvider());
        dto.setProviderOrderId(entity.getProviderOrderId());
        dto.setProviderQuoteId(entity.getProviderQuoteId());
        dto.setStatus(entity.getStatus());
        dto.setVehicleType(entity.getVehicleType());
        dto.setPickupAddress(entity.getPickupAddress());
        dto.setDropoffAddress(entity.getDropoffAddress());
        dto.setPickupContactName(entity.getPickupContactName());
        dto.setPickupContactPhone(entity.getPickupContactPhone());
        dto.setDropoffContactName(entity.getDropoffContactName());
        dto.setDropoffContactPhone(entity.getDropoffContactPhone());
        dto.setQuotedAmount(entity.getQuotedAmount());
        dto.setFinalAmount(entity.getFinalAmount());
        dto.setCurrency(entity.getCurrency());
        dto.setEstimatedPickupAt(entity.getEstimatedPickupAt());
        dto.setEstimatedDeliveryAt(entity.getEstimatedDeliveryAt());
        dto.setDriverName(entity.getDriverName());
        dto.setDriverPhone(entity.getDriverPhone());
        dto.setVehiclePlate(entity.getVehiclePlate());
        dto.setTrackingUrl(entity.getTrackingUrl());
        dto.setIdempotencyKey(entity.getIdempotencyKey());
        dto.setLastErrorCode(entity.getLastErrorCode());
        dto.setLastErrorMessage(entity.getLastErrorMessage());
        dto.setCreatedDate(entity.getCreatedDate());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }
}
