package com.nutalig.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.constant.TransportQuoteRequestStatus;
import com.nutalig.constant.TransportQuoteSourceType;
import com.nutalig.controller.transport.request.CreateTransportQuoteRequestBookingRequest;
import com.nutalig.controller.transport.request.CreateTransportQuoteRequestRequest;
import com.nutalig.controller.transport.request.SelectTransportQuoteRequest;
import com.nutalig.dto.TransportBookingDto;
import com.nutalig.dto.TransportQuoteDto;
import com.nutalig.dto.TransportQuoteRequestDto;
import com.nutalig.entity.PurchaseOrderDeliveryEntity;
import com.nutalig.entity.TransportBookingEntity;
import com.nutalig.entity.TransportConfigurationEntity;
import com.nutalig.entity.TransportQuoteEntity;
import com.nutalig.entity.TransportQuoteRequestEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.PurchaseOrderDeliveryRepository;
import com.nutalig.repository.TransportBookingRepository;
import com.nutalig.repository.TransportConfigurationRepository;
import com.nutalig.repository.TransportQuoteRepository;
import com.nutalig.repository.TransportQuoteRequestRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TransportQuoteRequestService {
    private final ObjectMapper objectMapper;
    private final TransportQuoteRequestRepository requestRepository;
    private final TransportQuoteRepository quoteRepository;
    private final TransportBookingRepository bookingRepository;
    private final TransportConfigurationRepository configurationRepository;
    private final PurchaseOrderDeliveryRepository deliveryRepository;

    @Transactional
    public TransportQuoteRequestDto create(CreateTransportQuoteRequestRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException, JsonProcessingException {
        validateSource(request);
        PurchaseOrderDeliveryEntity delivery = request.getSourceType() == TransportQuoteSourceType.PURCHASE_ORDER
                ? deliveryRepository.findById(request.getDeliveryId())
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery not found."))
                : null;

        TransportQuoteRequestEntity entity = new TransportQuoteRequestEntity();
        entity.setRequestNo("TQR-" + UUID.randomUUID());
        entity.setSourceType(request.getSourceType());
        entity.setPurchaseOrderNo(request.getSourceType() == TransportQuoteSourceType.PURCHASE_ORDER
                ? delivery.getPurchaseOrder().getPurchaseOrderNo()
                : request.getPurchaseOrderNo());
        entity.setDelivery(delivery);
        entity.setStatus(TransportQuoteRequestStatus.QUOTING);
        entity.setPickupAddressJson(objectMapper.writeValueAsString(request.getPickupAddress() == null
                ? purchaseOrderAddress(delivery, true) : request.getPickupAddress()));
        entity.setDropoffAddressJson(objectMapper.writeValueAsString(request.getDropoffAddress() == null
                ? purchaseOrderAddress(delivery, false) : request.getDropoffAddress()));
        entity.setPackageJson(objectMapper.writeValueAsString(request.getDeliveryPackage()));
        entity.setRequestedPickupAt(request.getRequestedPickupAt());
        entity.setExpiresAt(ZonedDateTime.now().plusMinutes(15));
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        entity = requestRepository.save(entity);

        List<TransportConfigurationEntity> configurations = configurationRepository
                .findByEnabledTrueAndLastTestStatusOrderByProviderAscAccountCodeAsc("SUCCESS");
        for (TransportConfigurationEntity configuration : configurations) {
            TransportQuoteEntity quote = new TransportQuoteEntity();
            quote.setQuoteRequest(entity);
            quote.setDelivery(delivery);
            quote.setTransportConfiguration(configuration);
            quote.setProvider(configuration.getProvider());
            quote.setStatus(com.nutalig.constant.TransportDeliveryStatus.QUOTE_REQUESTED);
            quote.setPickupAddress(entity.getPickupAddressJson());
            quote.setDropoffAddress(entity.getDropoffAddressJson());
            quote.setRequestPayload(entity.getPickupAddressJson());
            quote.setRequestedAt(ZonedDateTime.now());
            quote.setCreatedBy(userId);
            quoteRepository.save(quote);
        }
        if (configurations.isEmpty()) entity.setStatus(TransportQuoteRequestStatus.FAILED);
        return toDto(requestRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public TransportQuoteRequestDto get(Long id) throws DataNotFoundException {
        return toDto(find(id));
    }

    @Transactional
    public TransportQuoteRequestDto select(Long id, SelectTransportQuoteRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        TransportQuoteRequestEntity session = find(id);
        TransportQuoteEntity quote = quoteRepository.findById(request.getQuoteId())
                .orElseThrow(() -> new DataNotFoundException("Transport quote not found."));
        if (quote.getQuoteRequest() == null || !Objects.equals(quote.getQuoteRequest().getId(), id)) {
            throw new InvalidRequestException("Transport quote does not belong to this quote request.");
        }
        if (quote.getStatus() != com.nutalig.constant.TransportDeliveryStatus.QUOTE_READY
                || (quote.getExpiresAt() != null && quote.getExpiresAt().isBefore(ZonedDateTime.now()))) {
            throw new InvalidRequestException("Transport quote is not available for selection.");
        }
        session.setSelectedQuoteId(quote.getId());
        session.setUpdatedBy(userId);
        return toDto(requestRepository.save(session));
    }

    @Transactional
    public TransportBookingDto book(Long id, CreateTransportQuoteRequestBookingRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        TransportQuoteRequestEntity session = find(id);
        if (!Objects.equals(session.getSelectedQuoteId(), request.getQuoteId())) {
            throw new InvalidRequestException("Transport quote must be selected before booking.");
        }
        TransportQuoteEntity quote = quoteRepository.findById(request.getQuoteId())
                .orElseThrow(() -> new DataNotFoundException("Transport quote not found."));
        if (quote.getQuoteRequest() == null || !Objects.equals(quote.getQuoteRequest().getId(), id)) {
            throw new InvalidRequestException("Transport quote does not belong to this quote request.");
        }
        if (quote.getStatus() != com.nutalig.constant.TransportDeliveryStatus.QUOTE_READY
                || (quote.getExpiresAt() != null && quote.getExpiresAt().isBefore(ZonedDateTime.now()))) {
            throw new InvalidRequestException("Transport quote is no longer available for booking.");
        }
        var existing = bookingRepository.findByIdempotencyKey(request.getIdempotencyKey());
        if (existing.isPresent()) {
            if (existing.get().getQuoteRequest() == null
                    || !Objects.equals(existing.get().getQuoteRequest().getId(), id)) {
                throw new InvalidRequestException("Idempotency key is already used by another booking.");
            }
            return toBookingDto(existing.get());
        }

        TransportBookingEntity booking = new TransportBookingEntity();
        booking.setQuoteRequest(session);
        booking.setDelivery(session.getDelivery());
        booking.setQuote(quote);
        booking.setTransportConfiguration(quote.getTransportConfiguration());
        booking.setProvider(quote.getProvider());
        booking.setProviderQuoteId(quote.getProviderQuoteId());
        booking.setStatus(com.nutalig.constant.TransportDeliveryStatus.BOOKING_PENDING);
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
        return toBookingDto(bookingRepository.save(booking));
    }

    private void validateSource(CreateTransportQuoteRequestRequest request) throws InvalidRequestException {
        if (request.getSourceType() == TransportQuoteSourceType.PURCHASE_ORDER && request.getDeliveryId() == null) {
            throw new InvalidRequestException("deliveryId is required for PURCHASE_ORDER quote requests.");
        }
        if (request.getSourceType() == TransportQuoteSourceType.MANUAL
                && (request.getPickupAddress() == null || request.getDropoffAddress() == null)) {
            throw new InvalidRequestException("pickupAddress and dropoffAddress are required for MANUAL quote requests.");
        }
    }

    private Map<String, Object> purchaseOrderAddress(PurchaseOrderDeliveryEntity delivery, boolean pickup) {
        if (pickup) {
            return Map.of(
                    "name", StringUtils.defaultString(delivery.getPurchaseOrder().getSupplierNameSnapshot()),
                    "address", StringUtils.defaultString(delivery.getPurchaseOrder().getSupplierAddressSnapshot()),
                    "deliveryNo", StringUtils.defaultString(delivery.getDeliveryNo())
            );
        }
        return Map.of(
                "name", StringUtils.defaultString(delivery.getShippingLocationNameSnapshot()),
                "address", delivery.getShippingLocation() == null
                        ? "" : StringUtils.defaultString(delivery.getShippingLocation().getFullAddress()),
                "deliveryNo", StringUtils.defaultString(delivery.getDeliveryNo())
        );
    }

    private TransportQuoteRequestEntity find(Long id) throws DataNotFoundException {
        return requestRepository.findById(id)
                .orElseThrow(() -> new DataNotFoundException("Transport quote request not found."));
    }

    private TransportQuoteRequestDto toDto(TransportQuoteRequestEntity entity) {
        TransportQuoteRequestDto dto = new TransportQuoteRequestDto();
        dto.setId(entity.getId());
        dto.setRequestNo(entity.getRequestNo());
        dto.setSourceType(entity.getSourceType());
        dto.setPurchaseOrderNo(entity.getPurchaseOrderNo());
        dto.setDeliveryId(entity.getDelivery() == null ? null : entity.getDelivery().getId());
        dto.setStatus(entity.getStatus());
        dto.setPickupAddressJson(entity.getPickupAddressJson());
        dto.setDropoffAddressJson(entity.getDropoffAddressJson());
        dto.setPackageJson(entity.getPackageJson());
        dto.setRequestedPickupAt(entity.getRequestedPickupAt());
        dto.setSelectedQuoteId(entity.getSelectedQuoteId());
        dto.setExpiresAt(entity.getExpiresAt());
        dto.setQuotes(quoteRepository.findByQuoteRequest_IdOrderByQuotedAmountAsc(entity.getId()).stream()
                .map(this::toQuoteDto).toList());
        return dto;
    }

    private TransportQuoteDto toQuoteDto(TransportQuoteEntity entity) {
        TransportQuoteDto dto = new TransportQuoteDto();
        dto.setId(entity.getId());
        dto.setQuoteRequestId(entity.getQuoteRequest() == null ? null : entity.getQuoteRequest().getId());
        dto.setTransportConfigurationId(entity.getTransportConfiguration() == null ? null : entity.getTransportConfiguration().getId());
        dto.setDeliveryId(entity.getDelivery() == null ? null : entity.getDelivery().getId());
        dto.setProvider(entity.getProvider());
        dto.setProviderQuoteId(entity.getProviderQuoteId());
        dto.setStatus(entity.getStatus());
        dto.setQuoteStatus(entity.getStatus().name());
        dto.setVehicleType(entity.getVehicleType());
        dto.setPickupAddress(entity.getPickupAddress());
        dto.setDropoffAddress(entity.getDropoffAddress());
        dto.setQuotedAmount(entity.getQuotedAmount());
        dto.setCurrency(entity.getCurrency());
        dto.setEstimatedPickupAt(entity.getEstimatedPickupAt());
        dto.setEstimatedDeliveryAt(entity.getEstimatedDeliveryAt());
        dto.setExpiresAt(entity.getExpiresAt());
        dto.setErrorCode(entity.getLastErrorCode());
        dto.setErrorMessage(entity.getLastErrorMessage());
        dto.setCreatedDate(entity.getCreatedDate());
        return dto;
    }

    private TransportBookingDto toBookingDto(TransportBookingEntity entity) {
        TransportBookingDto dto = new TransportBookingDto();
        dto.setId(entity.getId());
        dto.setQuoteRequestId(entity.getQuoteRequest() == null ? null : entity.getQuoteRequest().getId());
        dto.setTransportConfigurationId(entity.getTransportConfiguration() == null ? null : entity.getTransportConfiguration().getId());
        dto.setDeliveryId(entity.getDelivery() == null ? null : entity.getDelivery().getId());
        dto.setQuoteId(entity.getQuote() == null ? null : entity.getQuote().getId());
        dto.setProvider(entity.getProvider());
        dto.setProviderOrderId(entity.getProviderOrderId());
        dto.setProviderQuoteId(entity.getProviderQuoteId());
        dto.setStatus(entity.getStatus());
        dto.setVehicleType(entity.getVehicleType());
        dto.setPickupAddress(entity.getPickupAddress());
        dto.setDropoffAddress(entity.getDropoffAddress());
        dto.setQuotedAmount(entity.getQuotedAmount());
        dto.setFinalAmount(entity.getFinalAmount());
        dto.setCurrency(entity.getCurrency());
        dto.setIdempotencyKey(entity.getIdempotencyKey());
        dto.setCreatedDate(entity.getCreatedDate());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }
}
