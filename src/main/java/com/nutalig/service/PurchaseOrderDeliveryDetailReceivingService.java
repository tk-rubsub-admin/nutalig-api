package com.nutalig.service;

import com.nutalig.constant.PurchaseOrderDeliveryDetailReceiveStatus;
import com.nutalig.constant.PurchaseOrderDeliveryStatus;
import com.nutalig.controller.purchaseorder.request.MarkPurchaseOrderDeliveryDetailReceivedRequest;
import com.nutalig.dto.CartonLabelScanDto;
import com.nutalig.dto.PurchaseOrderDeliveryDetailDto;
import com.nutalig.entity.PurchaseOrderDeliveryDetailEntity;
import com.nutalig.entity.PurchaseOrderDeliveryEntity;
import com.nutalig.exception.ConflictException;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.PurchaseOrderDeliveryRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PurchaseOrderDeliveryDetailReceivingService {
    private final CartonLabelService cartonLabelService;
    private final PurchaseOrderDeliveryRepository deliveryRepository;

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDeliveryDetailDto receive(
            String purchaseOrderNo,
            Long deliveryId,
            Long deliveryDetailId,
            MarkPurchaseOrderDeliveryDetailReceivedRequest request,
            String userId
    ) throws DataNotFoundException, InvalidRequestException, ConflictException {
        if (request == null) {
            throw new InvalidRequestException("request is required.");
        }
        CartonLabelScanDto scan = StringUtils.isBlank(request.getToken())
                ? cartonLabelService.scanDeliveryDetail(purchaseOrderNo, deliveryId, deliveryDetailId)
                : cartonLabelService.scan(request.getToken());
        if (!Objects.equals(scan.getPurchaseOrderNo(), purchaseOrderNo)
                || !Objects.equals(scan.getDeliveryId(), deliveryId)
                || !Objects.equals(scan.getDeliveryDetailId(), deliveryDetailId)) {
            throw new InvalidRequestException("QR token does not belong to this delivery detail.");
        }

        PurchaseOrderDeliveryEntity delivery = deliveryRepository.findAllByIdForUpdate(List.of(deliveryId))
                .stream()
                .filter(item -> Objects.equals(item.getPurchaseOrder().getPurchaseOrderNo(), purchaseOrderNo))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery not found."));
        if (delivery.getStatus() != PurchaseOrderDeliveryStatus.IN_TRANSIT
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.PARTIALLY_RECEIVED) {
            throw new InvalidRequestException("Delivery must be in transit or partially received.");
        }
        PurchaseOrderDeliveryDetailEntity detail = delivery.getDetails().stream()
                .filter(item -> Objects.equals(item.getId(), deliveryDetailId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery detail not found."));

        BigDecimal cartonCount = positiveInteger(request.getReceivedCartonCount(), "receivedCartonCount");
        BigDecimal piecesPerCarton = positiveInteger(request.getPiecesPerCarton(), "piecesPerCarton");
        BigDecimal receivedQuantity = cartonCount.multiply(piecesPerCarton);
        BigDecimal shippedQuantity = detail.getQuantity() == null ? BigDecimal.ZERO : detail.getQuantity();
        if (receivedQuantity.compareTo(shippedQuantity) > 0) {
            throw new InvalidRequestException("Received quantity exceeds the delivery detail quantity.");
        }

        if (detail.getReceiveStatus() == PurchaseOrderDeliveryDetailReceiveStatus.RECEIVED_AT_WAREHOUSE) {
            if (detail.getReceivedCartonCount() == null || detail.getReceivedPiecesPerCarton() == null
                    || cartonCount.compareTo(detail.getReceivedCartonCount()) != 0
                    || piecesPerCarton.compareTo(detail.getReceivedPiecesPerCarton()) != 0) {
                throw new ConflictException("This delivery detail was already received with different quantities.");
            }
            return toDto(detail);
        }

        detail.setReceivedCartonCount(cartonCount);
        detail.setReceivedPiecesPerCarton(piecesPerCarton);
        detail.setReceivedQuantity(receivedQuantity);
        detail.setWarehouseReceivedAt(ZonedDateTime.now());
        detail.setWarehouseReceivedBy(userId);
        detail.setReceiveStatus(PurchaseOrderDeliveryDetailReceiveStatus.RECEIVED_AT_WAREHOUSE);

        boolean allReceived = delivery.getDetails().stream()
                .allMatch(item -> item.getReceiveStatus() == PurchaseOrderDeliveryDetailReceiveStatus.RECEIVED_AT_WAREHOUSE);
        delivery.setStatus(allReceived
                ? PurchaseOrderDeliveryStatus.RECEIVED_AT_WAREHOUSE
                : PurchaseOrderDeliveryStatus.PARTIALLY_RECEIVED);
        if (allReceived) delivery.setReceivedAt(ZonedDateTime.now());
        deliveryRepository.save(delivery);
        return toDto(detail);
    }

    private BigDecimal positive(BigDecimal value, String field) throws InvalidRequestException {
        if (value == null || value.signum() <= 0) {
            throw new InvalidRequestException(field + " must be greater than 0.");
        }
        return value;
    }

    private BigDecimal positiveInteger(BigDecimal value, String field) throws InvalidRequestException {
        BigDecimal result = positive(value, field);
        if (result.stripTrailingZeros().scale() > 0) {
            throw new InvalidRequestException(field + " must be an integer.");
        }
        return result;
    }

    private PurchaseOrderDeliveryDetailDto toDto(PurchaseOrderDeliveryDetailEntity detail) {
        PurchaseOrderDeliveryDetailDto dto = new PurchaseOrderDeliveryDetailDto();
        dto.setId(detail.getId());
        dto.setScrapBoxId(detail.getScrapBox() == null ? null : detail.getScrapBox().getId());
        dto.setPurchaseOrderDetailId(detail.getPurchaseOrderDetail().getId());
        dto.setPurchaseOrderDetailComponentId(detail.getPurchaseOrderDetailComponent() == null
                ? null : detail.getPurchaseOrderDetailComponent().getId());
        dto.setProductName(detail.getProductNameSnapshot());
        dto.setComponentName(detail.getComponentNameSnapshot());
        dto.setQuantity(detail.getQuantity());
        dto.setCartonCount(detail.getCartonCount());
        dto.setPiecesPerCarton(detail.getPiecesPerCarton());
        dto.setReceivedCartonCount(detail.getReceivedCartonCount());
        dto.setReceivedPiecesPerCarton(detail.getReceivedPiecesPerCarton());
        dto.setReceivedQuantity(detail.getReceivedQuantity());
        dto.setReceiveStatus(detail.getReceiveStatus());
        dto.setWarehouseReceivedAt(detail.getWarehouseReceivedAt());
        dto.setWarehouseReceivedBy(detail.getWarehouseReceivedBy());
        dto.setNetWeightKg(detail.getNetWeightKg());
        dto.setGrossWeightKg(detail.getGrossWeightKg());
        dto.setLengthCm(detail.getLengthCm());
        dto.setWidthCm(detail.getWidthCm());
        dto.setHeightCm(detail.getHeightCm());
        dto.setCbmM3(detail.getCbmM3());
        dto.setSortOrder(detail.getSortOrder());
        return dto;
    }
}
