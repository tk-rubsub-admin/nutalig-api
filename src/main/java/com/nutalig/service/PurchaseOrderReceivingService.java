package com.nutalig.service;

import com.nutalig.constant.PurchaseOrderDeliveryStatus;
import com.nutalig.constant.GoodReceiptStatus;
import com.nutalig.constant.ActivityAction;
import com.nutalig.constant.ActivityActorType;
import com.nutalig.constant.ActivityEntityType;
import com.nutalig.constant.ActivitySource;
import com.nutalig.controller.purchaseorder.request.CreateGoodReceiptRequest;
import com.nutalig.controller.purchaseorder.request.ScheduleQcDateRequest;
import com.nutalig.dto.GoodReceiptDetailDto;
import com.nutalig.dto.GoodReceiptDto;
import com.nutalig.dto.QcWaitingItemDto;
import com.nutalig.entity.PurchaseOrderDeliveryDetailEntity;
import com.nutalig.entity.PurchaseOrderDeliveryEntity;
import com.nutalig.entity.PurchaseOrderEntity;
import com.nutalig.entity.GoodReceiptDetailEntity;
import com.nutalig.entity.GoodReceiptEntity;
import com.nutalig.entity.UserEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;
import com.nutalig.repository.PurchaseOrderDeliveryRepository;
import com.nutalig.repository.GoodReceiptRepository;
import com.nutalig.repository.QcInspectionRepository;
import com.nutalig.repository.UserRepository;
import com.nutalig.repository.PurchaseOrderRepository;
import com.nutalig.mapper.UserMapper;
import com.nutalig.utils.DateUtil;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.nutalig.constant.BusinessConstant.DocumentPrefix.GOODS_RECEIPT_PREFIX;

@Service
@RequiredArgsConstructor
public class PurchaseOrderReceivingService {
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderDeliveryRepository deliveryRepository;
    private final GoodReceiptRepository receiptRepository;
    private final QcInspectionRepository qcInspectionRepository;
    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final GeneratedIdSequenceService generatedIdSequenceService;
    private final PurchaseOrderStatusService purchaseOrderStatusService;
    private final ActivityHistoryService activityHistoryService;
    private final GoodReceiptStockMovementService stockMovementService;
    private final CalendarEventService calendarEventService;

    @Transactional(readOnly = true)
    public GoodReceiptDto getReceiveContext(String purchaseOrderNo, Long deliveryId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderDeliveryEntity delivery = findDelivery(purchaseOrderNo, deliveryId);
        if (delivery.getStatus() != PurchaseOrderDeliveryStatus.IN_TRANSIT
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.PARTIALLY_RECEIVED
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.RECEIVED_AT_WAREHOUSE
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.STORE_RECEIVE_CONFIRMED) {
            throw new InvalidRequestException("Delivery must be in transit, partially received, or received at warehouse.");
        }
        GoodReceiptDto dto = baseDto(delivery);
        dto.setDetails(buildContextDetails(delivery));
        return dto;
    }

    @Transactional(readOnly = true)
    public List<GoodReceiptDto> getReceipts(String purchaseOrderNo, Long deliveryId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderDeliveryEntity delivery = findDelivery(purchaseOrderNo, deliveryId);
        return receiptRepository.findByDelivery_IdOrderByCreatedDateDesc(deliveryId).stream()
                .map(receipt -> mapReceipt(receipt, delivery))
                .toList();
    }

    @Transactional(readOnly = true)
    public Pageable<GoodReceiptDto> searchReceipts(Integer page, Integer size, String receiptNo,
                                                   String purchaseOrderNo, GoodReceiptStatus status,
                                                   java.time.LocalDate receivedDateStart,
                                                   java.time.LocalDate receivedDateEnd) {
        int pageNumber = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1 ? 10 : Math.min(size, 100);
        var result = receiptRepository.search(
                blankToNull(receiptNo), blankToNull(purchaseOrderNo), status,
                receivedDateStart, receivedDateEnd,
                PageRequest.of(
                pageNumber - 1,
                pageSize,
                Sort.by(Sort.Direction.DESC, "createdDate")
        ));
        Pageable<GoodReceiptDto> response = new Pageable<>();
        response.setRecords(result.getContent().stream()
                .map(receipt -> mapReceipt(receipt, receipt.getDelivery()))
                .toList());
        response.setPagination(Pagination.build(result));
        return response;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Transactional(readOnly = true)
    public GoodReceiptDto getReceipt(String receiptNo) throws DataNotFoundException {
        GoodReceiptEntity receipt = receiptRepository.findById(receiptNo)
                .orElseThrow(() -> new DataNotFoundException("Receipt " + receiptNo + " not found."));
        return mapReceipt(receipt, receipt.getDelivery());
    }

    @Transactional(readOnly = true)
    public List<QcWaitingItemDto> listQcWaitingItems() {
        List<QcWaitingItemDto> result = new ArrayList<>();
        receiptRepository.findByScheduledQcDateIsNotNullAndStatusOrderByScheduledQcDateAscCreatedDateAsc(
                        GoodReceiptStatus.CONFIRMED).forEach(receipt -> {
            List<QcWaitingItemDto.Detail> waitingDetails = new ArrayList<>();
            receipt.getDetails().forEach(detail -> {
                    BigDecimal allocated = qcInspectionRepository.sumActiveInspectedQuantity(detail.getId(), null);
                    BigDecimal received = detail.getReceivedQuantity() == null
                            ? BigDecimal.ZERO : detail.getReceivedQuantity();
                    BigDecimal activeAllocated = allocated == null ? BigDecimal.ZERO : allocated;
                    BigDecimal available = received.subtract(activeAllocated).max(BigDecimal.ZERO);
                    if (available.signum() <= 0) return;

                    QcWaitingItemDto.Detail waitingDetail = new QcWaitingItemDto.Detail();
                    waitingDetail.setGoodReceiptDetailId(detail.getId());
                    waitingDetail.setDeliveryDetailId(detail.getDeliveryDetail().getId());
                    waitingDetail.setProductName(detail.getDeliveryDetail().getProductNameSnapshot());
                    waitingDetail.setComponentName(detail.getDeliveryDetail().getComponentNameSnapshot());
                    waitingDetail.setLotNo(detail.getLotNo());
                    waitingDetail.setReceivedQuantity(received);
                    waitingDetail.setAllocatedQuantity(activeAllocated);
                    waitingDetail.setAvailableQuantity(available);
                    waitingDetails.add(waitingDetail);
                });
            if (waitingDetails.isEmpty()) return;

            QcWaitingItemDto item = new QcWaitingItemDto();
            item.setScheduledQcDate(receipt.getScheduledQcDate());
            item.setReceiptNo(receipt.getReceiptNo());
            item.setPurchaseOrderNo(receipt.getPurchaseOrder().getPurchaseOrderNo());
            item.setDeliveryId(receipt.getDelivery().getId());
            item.setDeliveryNo(receipt.getDelivery().getDeliveryNo());
            item.setProductName(waitingDetails.stream().map(QcWaitingItemDto.Detail::getProductName)
                    .filter(StringUtils::isNotBlank).distinct().collect(Collectors.joining(", ")));
            item.setComponentName(waitingDetails.stream().map(QcWaitingItemDto.Detail::getComponentName)
                    .filter(StringUtils::isNotBlank).distinct().collect(Collectors.joining(", ")));
            item.setLotNo(waitingDetails.stream().map(QcWaitingItemDto.Detail::getLotNo)
                    .filter(StringUtils::isNotBlank).distinct().collect(Collectors.joining(", ")));
            item.setReceivedQuantity(waitingDetails.stream().map(QcWaitingItemDto.Detail::getReceivedQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            item.setAllocatedQuantity(waitingDetails.stream().map(QcWaitingItemDto.Detail::getAllocatedQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            item.setAvailableQuantity(waitingDetails.stream().map(QcWaitingItemDto.Detail::getAvailableQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add));
            item.setQcStatus(item.getAllocatedQuantity().signum() == 0 ? "WAITING_QC" : "IN_PROGRESS");
            item.setDetails(waitingDetails);
            result.add(item);
        });
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public GoodReceiptDto createReceipt(
            String purchaseOrderNo, Long deliveryId, CreateGoodReceiptRequest request, String userId
    ) throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        LocalDate scheduledDeliveryDate = purchaseOrder.getSalesOrder() == null
                ? null
                : purchaseOrder.getSalesOrder().getDeliveryDate();
        if (scheduledDeliveryDate == null) {
            throw new InvalidRequestException("Sales order deliveryDate is required to create good receipt.");
        }
        PurchaseOrderDeliveryEntity delivery = findDeliveryForUpdate(purchaseOrderNo, deliveryId);
        if (delivery.getStatus() != PurchaseOrderDeliveryStatus.IN_TRANSIT
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.PARTIALLY_RECEIVED
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.RECEIVED_AT_WAREHOUSE
                && delivery.getStatus() != PurchaseOrderDeliveryStatus.STORE_RECEIVE_CONFIRMED) {
            throw new InvalidRequestException("Delivery must be in transit, partially received, or received at warehouse.");
        }
        if (request == null || request.getDetails() == null || request.getDetails().isEmpty()) {
            throw new InvalidRequestException("At least one receipt detail is required.");
        }
        if (request.getWarehouseId() == null || request.getWarehouseId() <= 0) {
            throw new InvalidRequestException("warehouseId is required.");
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        Map<Long, PurchaseOrderDeliveryDetailEntity> deliveryDetails = delivery.getDetails().stream()
                .filter(detail -> detail.getId() != null)
                .collect(Collectors.toMap(PurchaseOrderDeliveryDetailEntity::getId, Function.identity()));
        Map<Long, Totals> previous = previousTotals(delivery);
        Set<Long> selectedIds = new HashSet<>();
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        GoodReceiptEntity receipt = new GoodReceiptEntity();
        receipt.setReceiptNo(generatedIdSequenceService.getNextIdWithMonth(GOODS_RECEIPT_PREFIX, 4));
        receipt.setPurchaseOrder(purchaseOrder);
        receipt.setDelivery(delivery);
        receipt.setWarehouseId(request.getWarehouseId());
        receipt.setReceivedDate(Optional.ofNullable(request.getReceivedDate()).orElse(LocalDate.now(DateUtil.getTimeZone())));
        receipt.setScheduledDeliveryDate(scheduledDeliveryDate);
        receipt.setScheduledQcDate(request.getScheduledQcDate());
        receipt.setReceivedBy(user);
        receipt.setStatus(GoodReceiptStatus.CONFIRMED);
        receipt.setRemark(StringUtils.trimToNull(request.getRemark()));
        receipt.setCreatedDate(now);
        receipt.setUpdatedDate(now);

        for (CreateGoodReceiptRequest.Detail input : request.getDetails()) {
            if (input == null || input.getDeliveryDetailId() == null) {
                throw new InvalidRequestException("deliveryDetailId is required.");
            }
            if (!selectedIds.add(input.getDeliveryDetailId())) {
                throw new InvalidRequestException("Duplicate deliveryDetailId in receipt request.");
            }
            PurchaseOrderDeliveryDetailEntity deliveryDetail = deliveryDetails.get(input.getDeliveryDetailId());
            if (deliveryDetail == null) {
                throw new InvalidRequestException("Receipt detail does not belong to this delivery.");
            }
            BigDecimal received = nonNegative(input.getReceivedQuantity(), "receivedQuantity");
            BigDecimal shipped = valueOrZero(deliveryDetail.getQuantity());
            BigDecimal alreadyHandled = previous.getOrDefault(input.getDeliveryDetailId(), Totals.ZERO).handled();
            BigDecimal remaining = shipped.subtract(alreadyHandled).max(BigDecimal.ZERO);
            if (received.compareTo(remaining) > 0) {
                throw new InvalidRequestException("Receipt quantity exceeds the remaining delivery quantity.");
            }
            if (received.signum() <= 0) {
                throw new InvalidRequestException("Receipt detail must have a quantity.");
            }
            if (input.getExpiryDate() != null && input.getExpiryDate().isBefore(receipt.getReceivedDate())) {
                throw new InvalidRequestException("expiryDate cannot be before receivedDate.");
            }
            if (received.signum() > 0 && (input.getWarehouseLocationId() == null || input.getWarehouseLocationId() <= 0)) {
                throw new InvalidRequestException("warehouseLocationId is required for received quantity.");
            }
            GoodReceiptDetailEntity detail = new GoodReceiptDetailEntity();
            detail.setDeliveryDetail(deliveryDetail);
            detail.setShippedQuantity(shipped);
            detail.setReceivedQuantity(received);
            detail.setLotNo(StringUtils.trimToNull(input.getLotNo()));
            detail.setExpiryDate(input.getExpiryDate());
            detail.setWarehouseLocationId(input.getWarehouseLocationId());
            detail.setRemark(StringUtils.trimToNull(input.getRemark()));
            receipt.addDetail(detail);
        }

        // Flush the cascaded receipt details first so stock movements can reference
        // their generated IDs through the non-nullable receiptDetail relation.
        receiptRepository.saveAndFlush(receipt);
//        stockMovementService.recordReceipt(receipt, userId);
        refreshDeliveryStatus(delivery);
        purchaseOrderStatusService.refresh(purchaseOrder);
        calendarEventService.syncPurchaseOrderWarehouseEvent(purchaseOrder, userId);
        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                purchaseOrderNo,
                userId,
                ActivityActorType.USER,
                ActivityAction.CREATE,
                ActivitySource.API,
                "สร้างเอกสารรับสินค้า " + receipt.getReceiptNo(),
                buildAuditDetail(receipt, "NONE", GoodReceiptStatus.CONFIRMED.name(), delivery.getStatus().name())
        );
        return mapReceipt(receipt, delivery);
    }

    @Transactional(rollbackFor = Exception.class)
    public GoodReceiptDto cancelReceipt(String receiptNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        GoodReceiptEntity receipt = receiptRepository
                .findById(receiptNo)
                .orElseThrow(() -> new DataNotFoundException("Receipt " + receiptNo + " not found."));
        if (receipt.getStatus() != GoodReceiptStatus.CONFIRMED) {
            throw new InvalidRequestException("Only confirmed receipt can be cancelled.");
        }
        userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        receipt.setStatus(GoodReceiptStatus.CANCELLED);
        receipt.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        receiptRepository.save(receipt);
        stockMovementService.reverseReceipt(receipt, userId);
        refreshDeliveryStatus(receipt.getDelivery());
        purchaseOrderStatusService.refresh(receipt.getPurchaseOrder());
        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                receipt.getPurchaseOrder().getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.STATUS_CHANGE,
                ActivitySource.API,
                "ยกเลิกเอกสารรับสินค้า " + receiptNo,
                buildAuditDetail(receipt, GoodReceiptStatus.CONFIRMED.name(), GoodReceiptStatus.CANCELLED.name(), receipt.getDelivery().getStatus().name())
        );
        return mapReceipt(receipt, receipt.getDelivery());
    }

    @Transactional(rollbackFor = Exception.class)
    public GoodReceiptDto scheduleQcDate(String receiptNo, ScheduleQcDateRequest request)
            throws DataNotFoundException, InvalidRequestException {
        GoodReceiptEntity receipt = receiptRepository.findById(receiptNo)
                .orElseThrow(() -> new DataNotFoundException("Receipt " + receiptNo + " not found."));
        if (receipt.getStatus() == GoodReceiptStatus.CANCELLED) {
            throw new InvalidRequestException("Cancelled receipt cannot schedule QC.");
        }
        receipt.setScheduledQcDate(request == null ? null : request.getScheduledQcDate());
        receipt.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        return mapReceipt(receiptRepository.save(receipt), receipt.getDelivery());
    }

    private Map<String, Object> buildAuditDetail(GoodReceiptEntity receipt, String statusBefore,
                                                   String statusAfter, String deliveryStatusAfter) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("receiptNo", receipt.getReceiptNo());
        detail.put("deliveryId", receipt.getDelivery().getId());
        detail.put("statusBefore", statusBefore);
        detail.put("statusAfter", statusAfter);
        detail.put("deliveryStatusAfter", deliveryStatusAfter);
        detail.put("warehouseId", receipt.getWarehouseId());
        detail.put("receivedDate", receipt.getReceivedDate());
        detail.put("remark", receipt.getRemark());
        detail.put("details", receipt.getDetails().stream().map(detailEntity -> Map.of(
                "deliveryDetailId", detailEntity.getDeliveryDetail().getId(),
                "shippedQuantity", valueOrZero(detailEntity.getShippedQuantity()),
                "receivedQuantity", valueOrZero(detailEntity.getReceivedQuantity()),
                "lotNo", detailEntity.getLotNo()
        )).toList());
        return detail;
    }

    private PurchaseOrderDeliveryEntity findDeliveryForUpdate(String purchaseOrderNo, Long deliveryId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderDeliveryEntity delivery = findDelivery(purchaseOrderNo, deliveryId);
        return deliveryRepository.findAllByIdForUpdate(List.of(deliveryId)).stream()
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery " + deliveryId + " not found."));
    }

    private PurchaseOrderDeliveryEntity findDelivery(String purchaseOrderNo, Long deliveryId)
            throws DataNotFoundException, InvalidRequestException {
        if (deliveryId == null) throw new InvalidRequestException("deliveryId is required.");
        purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        PurchaseOrderDeliveryEntity delivery = deliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery " + deliveryId + " not found."));
        if (!purchaseOrderNo.equals(delivery.getPurchaseOrder().getPurchaseOrderNo())) {
            throw new InvalidRequestException("Delivery does not belong to this purchase order.");
        }
        return delivery;
    }

    private void refreshDeliveryStatus(PurchaseOrderDeliveryEntity delivery) {
        List<GoodReceiptDetailEntity> details = receiptRepository
                .findByDelivery_IdOrderByCreatedDateDesc(delivery.getId()).stream()
                .filter(receipt -> receipt.getStatus() == GoodReceiptStatus.CONFIRMED)
                .flatMap(receipt -> receipt.getDetails().stream())
                .toList();
        Map<Long, Totals> totals = new HashMap<>();
        details.forEach(detail -> totals.merge(detail.getDeliveryDetail().getId(),
                new Totals(valueOrZero(detail.getReceivedQuantity())),
                Totals::add));
        boolean anyHandled = false;
        boolean allHandled = true;
        for (PurchaseOrderDeliveryDetailEntity detail : delivery.getDetails()) {
            Totals total = totals.getOrDefault(detail.getId(), Totals.ZERO);
            BigDecimal shipped = valueOrZero(detail.getQuantity());
            anyHandled |= total.handled().signum() > 0;
            allHandled &= total.handled().compareTo(shipped) >= 0;
        }
        if (allHandled && !delivery.getDetails().isEmpty()) {
            delivery.setStatus(PurchaseOrderDeliveryStatus.STORE_RECEIVE_CONFIRMED);
            delivery.setReceivedAt(ZonedDateTime.now(DateUtil.getTimeZone()));
        } else if (anyHandled) {
            delivery.setStatus(PurchaseOrderDeliveryStatus.PARTIALLY_RECEIVED);
        } else {
            delivery.setStatus(PurchaseOrderDeliveryStatus.IN_TRANSIT);
            delivery.setReceivedAt(null);
        }
        deliveryRepository.save(delivery);
    }

    private List<GoodReceiptDetailDto> buildContextDetails(PurchaseOrderDeliveryEntity delivery) {
        Map<Long, Totals> previous = previousTotals(delivery);
        return delivery.getDetails().stream().map(detail -> {
            BigDecimal shipped = valueOrZero(detail.getQuantity());
            Totals total = previous.getOrDefault(detail.getId(), Totals.ZERO);
            GoodReceiptDetailDto dto = baseDetailDto(detail);
            dto.setShippedQuantity(shipped);
            dto.setReceivedQuantity(detail.getReceivedQuantity());
            dto.setReceivedQuantityToDate(total.received);
            dto.setRemainingQuantity(shipped.subtract(
                    total.handled().max(valueOrZero(detail.getReceivedQuantity()))
            ).max(BigDecimal.ZERO));
            return dto;
        }).toList();
    }

    private Map<Long, Totals> previousTotals(PurchaseOrderDeliveryEntity delivery) {
        return receiptRepository.findByDelivery_IdOrderByCreatedDateDesc(delivery.getId()).stream()
                .filter(receipt -> receipt.getStatus() == GoodReceiptStatus.CONFIRMED)
                .flatMap(receipt -> receipt.getDetails().stream())
                .collect(Collectors.toMap(
                        detail -> detail.getDeliveryDetail().getId(),
                        detail -> new Totals(valueOrZero(detail.getReceivedQuantity())),
                        Totals::add));
    }

    private GoodReceiptDto baseDto(PurchaseOrderDeliveryEntity delivery) {
        GoodReceiptDto dto = new GoodReceiptDto();
        dto.setPurchaseOrderNo(delivery.getPurchaseOrder().getPurchaseOrderNo());
        dto.setDeliveryId(delivery.getId());
        dto.setDeliveryNo(delivery.getDeliveryNo());
        dto.setDeliveryStatus(delivery.getStatus());
        dto.setSupplierName(delivery.getPurchaseOrder().getSupplierNameSnapshot() != null
                ? delivery.getPurchaseOrder().getSupplierNameSnapshot()
                : delivery.getPurchaseOrder().getSupplier().getSupplierName());
        dto.setShippingMethod(delivery.getShippingMethod());
        dto.setTrackingNumber(delivery.getTrackingNumber());
        dto.setScheduledDeliveryDate(delivery.getPurchaseOrder().getSalesOrder() == null
                ? null
                : delivery.getPurchaseOrder().getSalesOrder().getDeliveryDate());
        if (delivery.getSupplierShippingRoute() != null
                && delivery.getSupplierShippingRoute().getShippingRoute() != null) {
            var route = delivery.getSupplierShippingRoute().getShippingRoute();
            dto.setShippingRouteCode(route.getRouteCode());
            dto.setOriginLocationName(route.getOriginLocation() == null ? null : route.getOriginLocation().getName());
            dto.setDestinationLocationName(route.getDestinationLocation() == null ? null : route.getDestinationLocation().getName());
        }
        dto.setWarehouseId(null);
        return dto;
    }

    private GoodReceiptDto mapReceipt(GoodReceiptEntity receipt, PurchaseOrderDeliveryEntity delivery) {
        GoodReceiptDto dto = baseDto(delivery);
        dto.setReceiptNo(receipt.getReceiptNo());
        dto.setWarehouseId(receipt.getWarehouseId());
        dto.setReceivedDate(receipt.getReceivedDate());
        dto.setScheduledQcDate(receipt.getScheduledQcDate());
        dto.setReceivedBy(receipt.getReceivedBy() == null ? null : userMapper.toDto(receipt.getReceivedBy()));
        dto.setStatus(receipt.getStatus());
        dto.setRemark(receipt.getRemark());
        dto.setCreatedDate(receipt.getCreatedDate());
        dto.setDetails(receipt.getDetails().stream().map(detail -> {
            GoodReceiptDetailDto dtoDetail = baseDetailDto(detail.getDeliveryDetail());
            dtoDetail.setId(detail.getId());
            dtoDetail.setShippedQuantity(detail.getShippedQuantity());
            dtoDetail.setReceivedQuantity(detail.getReceivedQuantity());
            dtoDetail.setLotNo(detail.getLotNo());
            dtoDetail.setExpiryDate(detail.getExpiryDate());
            dtoDetail.setWarehouseLocationId(detail.getWarehouseLocationId());
            dtoDetail.setRemark(detail.getRemark());
            return dtoDetail;
        }).toList());
        return dto;
    }

    private GoodReceiptDetailDto baseDetailDto(PurchaseOrderDeliveryDetailEntity detail) {
        GoodReceiptDetailDto dto = new GoodReceiptDetailDto();
        dto.setDeliveryDetailId(detail.getId());
        dto.setPurchaseOrderDetailId(detail.getPurchaseOrderDetail().getId());
        dto.setPurchaseOrderDetailComponentId(detail.getPurchaseOrderDetailComponent() == null
                ? null : detail.getPurchaseOrderDetailComponent().getId());
        dto.setProductName(detail.getProductNameSnapshot());
        dto.setComponentName(detail.getComponentNameSnapshot());
        return dto;
    }

    private BigDecimal nonNegative(BigDecimal value, String field) throws InvalidRequestException {
        BigDecimal result = valueOrZero(value);
        if (result.signum() < 0) throw new InvalidRequestException(field + " must not be negative.");
        return result;
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private record Totals(BigDecimal received) {
        private static final Totals ZERO = new Totals(BigDecimal.ZERO);

        private Totals add(Totals other) {
            return new Totals(received.add(other.received));
        }

        private BigDecimal handled() {
            return received;
        }
    }
}
