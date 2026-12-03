package com.nutalig.service;

import com.nutalig.constant.CalendarEventStyleRegistry;
import com.nutalig.constant.CalendarEventType;
import com.nutalig.controller.user.request.CreateMyCalendarEventRequest;
import com.nutalig.controller.user.request.UpdateMyCalendarEventRequest;
import com.nutalig.controller.request.DateTimeRangeModelRequest;
import com.nutalig.dto.CalendarEventDto;
import com.nutalig.entity.CalendarEventEntity;
import com.nutalig.entity.CalendarEventAudienceEntity;
import com.nutalig.entity.PurchaseOrderEntity;
import com.nutalig.entity.UserEntity;
import com.nutalig.constant.PurchaseOrderDeliveryStatus;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.CalendarEventRepository;
import com.nutalig.repository.CalendarEventAudienceRepository;
import com.nutalig.repository.UserRepository;
import com.nutalig.repository.PurchaseOrderDeliveryRepository;
import com.nutalig.utils.DateUtil;
import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CalendarEventService {

    private final CalendarEventRepository calendarEventRepository;
    private final CalendarEventAudienceRepository calendarEventAudienceRepository;
    private final UserRepository userRepository;
    private final PurchaseOrderDeliveryRepository purchaseOrderDeliveryRepository;

    private static final String PURCHASE_ORDER_SOURCE = "PURCHASE_ORDER";
    private static final String AUDIENCE_ROLE = "ROLE";
    private static final String AUDIENCE_USER = "USER";
    private static final Set<String> PROCUREMENT_ROLES = Set.of(
            "PROCUREMENT", "PROCUREMENT_ADMIN", "PROCUREMENT_MANAGER", "PROCUREMENT_MANAGE");
    private static final Set<String> WAREHOUSE_ROLES = Set.of(
            "RECEIVER", "RECEIVER_PAK_KLONG");

    @Transactional(readOnly = true)
    public List<CalendarEventDto> getCalendarEvents(String userId, String roleCode,
                                                    DateTimeRangeModelRequest request) {
        List<CalendarEventEntity> events;
        if (request != null && request.getStart() != null && request.getEnd() != null) {
            events = calendarEventRepository.findVisibleEventsInRange(
                    CalendarEventType.PRIVATE,
                    userId,
                    roleCode,
                    request.getEnd(),
                    request.getStart()
            );
        } else {
            events = calendarEventRepository.findVisibleEvents(CalendarEventType.PRIVATE, userId, roleCode);
        }

        return events.stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<CalendarEventDto> getMyPrivateCalendarEvents(String userId, DateTimeRangeModelRequest request) {
        List<CalendarEventEntity> events;
        if (request != null && request.getStart() != null && request.getEnd() != null) {
            events = calendarEventRepository
                    .findAllByActiveTrueAndEventTypeAndCreatedByAndStartAtLessThanEqualAndEndAtGreaterThanEqualOrderByStartAtAsc(
                            CalendarEventType.PRIVATE,
                            userId,
                            request.getEnd(),
                            request.getStart()
                    );
        } else {
            events = calendarEventRepository.findAllByActiveTrueAndEventTypeAndCreatedByOrderByStartAtAsc(
                    CalendarEventType.PRIVATE,
                    userId
            );
        }

        return events.stream().map(this::toDto).toList();
    }

    @Transactional
    public CalendarEventDto createMyCalendarEvent(String userId, CreateMyCalendarEventRequest request)
            throws InvalidRequestException {
        if (request == null || StringUtils.isBlank(request.getTitle())) {
            throw new InvalidRequestException("Event title is required.");
        }
        if (request.getStart() == null || request.getEnd() == null) {
            throw new InvalidRequestException("Event start and end are required.");
        }
        if (request.getEnd().isBefore(request.getStart())) {
            throw new InvalidRequestException("Event end must be after or equal to start.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        CalendarEventType eventType = CalendarEventType.PRIVATE;

        CalendarEventEntity entity = new CalendarEventEntity();
        entity.setTitle(StringUtils.trimToNull(request.getTitle()));
        entity.setDescription(StringUtils.trimToNull(request.getDescription()));
        entity.setEventType(eventType);
        entity.setStatus("ACTIVE");
        entity.setStartAt(request.getStart());
        entity.setEndAt(request.getEnd());
        entity.setAllDay(Boolean.TRUE.equals(request.getAllDay()));
        entity.setColorCode(CalendarEventStyleRegistry.resolveColorCode(eventType));
        entity.setRemark(StringUtils.trimToNull(request.getRemark()));
        entity.setActive(Boolean.TRUE);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        entity.setCreatedDate(now);
        entity.setUpdatedDate(now);

        return toDto(calendarEventRepository.save(entity));
    }

    @Transactional
    public CalendarEventDto updateMyPrivateCalendarEvent(
            String userId,
            Long eventId,
            UpdateMyCalendarEventRequest request
    ) throws InvalidRequestException, DataNotFoundException {
        if (request == null || StringUtils.isBlank(request.getTitle())) {
            throw new InvalidRequestException("Event title is required.");
        }
        if (request.getStart() == null || request.getEnd() == null) {
            throw new InvalidRequestException("Event start and end are required.");
        }
        if (request.getEnd().isBefore(request.getStart())) {
            throw new InvalidRequestException("Event end must be after or equal to start.");
        }

        CalendarEventEntity entity = calendarEventRepository
                .findByIdAndActiveTrueAndEventTypeAndCreatedBy(eventId, CalendarEventType.PRIVATE, userId)
                .orElseThrow(() -> new DataNotFoundException("Calendar event not found"));

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        entity.setTitle(StringUtils.trimToNull(request.getTitle()));
        entity.setDescription(StringUtils.trimToNull(request.getDescription()));
        entity.setStartAt(request.getStart());
        entity.setEndAt(request.getEnd());
        entity.setAllDay(Boolean.TRUE.equals(request.getAllDay()));
        entity.setRemark(StringUtils.trimToNull(request.getRemark()));
        entity.setUpdatedBy(userId);
        entity.setUpdatedDate(now);

        return toDto(calendarEventRepository.save(entity));
    }

    @Transactional
    public void deleteMyPrivateCalendarEvent(String userId, Long eventId) throws DataNotFoundException {
        CalendarEventEntity entity = calendarEventRepository
                .findByIdAndActiveTrueAndEventTypeAndCreatedBy(eventId, CalendarEventType.PRIVATE, userId)
                .orElseThrow(() -> new DataNotFoundException("Calendar event not found"));

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        entity.setActive(Boolean.FALSE);
        entity.setUpdatedBy(userId);
        entity.setUpdatedDate(now);

        calendarEventRepository.save(entity);
    }

    @Transactional
    public void upsertPurchaseOrderProductionEvent(PurchaseOrderEntity purchaseOrder, LocalDate expectedDate,
                                                   String updatedBy) {
        upsertPurchaseOrderEvent(purchaseOrder, CalendarEventType.PO_PRODUCTION_DUE, expectedDate,
                "PO " + purchaseOrder.getPurchaseOrderNo() + " ผลิตเสร็จโดยประมาณ",
                "วันที่คาดว่าจะผลิตเสร็จ", updatedBy, PROCUREMENT_ROLES);
    }

    @Transactional
    public void upsertPurchaseOrderWarehouseEvent(PurchaseOrderEntity purchaseOrder, LocalDate expectedDate,
                                                   String updatedBy) {
        upsertPurchaseOrderEvent(purchaseOrder, CalendarEventType.PO_WAREHOUSE_ARRIVAL, expectedDate,
                "PO " + purchaseOrder.getPurchaseOrderNo() + " ถึงคลังโดยประมาณ",
                "วันที่คาดว่าจะถึงคลัง", updatedBy,
                joinRoles(PROCUREMENT_ROLES, WAREHOUSE_ROLES));
    }

    @Transactional
    public void syncPurchaseOrderWarehouseEvent(PurchaseOrderEntity purchaseOrder, String updatedBy) {
        if (purchaseOrder == null) return;
        List<com.nutalig.entity.PurchaseOrderDeliveryEntity> deliveries =
                purchaseOrderDeliveryRepository.findAllByPurchaseOrder_PurchaseOrderNo(
                        purchaseOrder.getPurchaseOrderNo());
        List<com.nutalig.entity.PurchaseOrderDeliveryEntity> inTransit = deliveries.stream()
                .filter(delivery -> delivery.getStatus() == PurchaseOrderDeliveryStatus.IN_TRANSIT
                        || delivery.getStatus() == PurchaseOrderDeliveryStatus.PARTIALLY_RECEIVED)
                .filter(delivery -> delivery.getExpectedWarehouseDate() != null)
                .toList();
        if (!inTransit.isEmpty()) {
            upsertPurchaseOrderWarehouseEvent(purchaseOrder,
                    inTransit.stream().map(com.nutalig.entity.PurchaseOrderDeliveryEntity::getExpectedWarehouseDate)
                            .min(LocalDate::compareTo).orElse(null), updatedBy);
            return;
        }
        CalendarEventEntity existing = calendarEventRepository
                .findFirstBySourceModuleAndSourceIdAndEventType(
                        PURCHASE_ORDER_SOURCE, purchaseOrder.getPurchaseOrderNo(),
                        CalendarEventType.PO_WAREHOUSE_ARRIVAL)
                .orElse(null);
        if (existing == null) return;
        boolean hasUnfinishedDelivery = deliveries.stream()
                .anyMatch(delivery -> delivery.getStatus() != PurchaseOrderDeliveryStatus.CANCELLED
                        && delivery.getStatus() != PurchaseOrderDeliveryStatus.RECEIVED_AT_WAREHOUSE
                        && delivery.getStatus() != PurchaseOrderDeliveryStatus.STORE_RECEIVE_CONFIRMED
                        && delivery.getStatus() != PurchaseOrderDeliveryStatus.RECEIVED_WITH_ISSUE);
        if (!hasUnfinishedDelivery) {
            LocalDate completedDate = deliveries.stream()
                    .map(com.nutalig.entity.PurchaseOrderDeliveryEntity::getReceivedAt)
                    .filter(java.util.Objects::nonNull)
                    .map(value -> value.withZoneSameInstant(DateUtil.getTimeZone()).toLocalDate())
                    .max(LocalDate::compareTo)
                    .orElse(LocalDate.now(DateUtil.getTimeZone()));
            completePurchaseOrderEvent(purchaseOrder, CalendarEventType.PO_WAREHOUSE_ARRIVAL,
                    completedDate, updatedBy);
        }
    }

    @Transactional
    public void completePurchaseOrderEvent(PurchaseOrderEntity purchaseOrder, CalendarEventType eventType,
                                            LocalDate actualDate, String updatedBy) {
        CalendarEventEntity event = calendarEventRepository
                .findFirstBySourceModuleAndSourceIdAndEventType(
                        PURCHASE_ORDER_SOURCE, purchaseOrder.getPurchaseOrderNo(), eventType)
                .orElse(null);
        if (event == null) return;
        event.setStartAt(startOfDay(actualDate));
        event.setEndAt(startOfDay(actualDate.plusDays(1)));
        event.setStatus("COMPLETED");
        event.setUpdatedBy(updatedBy);
        event.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        calendarEventRepository.save(event);
    }

    @Transactional
    public void deactivatePurchaseOrderEvent(PurchaseOrderEntity purchaseOrder, CalendarEventType eventType,
                                             String updatedBy) {
        calendarEventRepository.findFirstBySourceModuleAndSourceIdAndEventType(
                        PURCHASE_ORDER_SOURCE, purchaseOrder.getPurchaseOrderNo(), eventType)
                .ifPresent(event -> {
                    event.setActive(Boolean.FALSE);
                    event.setStatus("INACTIVE");
                    event.setUpdatedBy(updatedBy);
                    event.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
                    calendarEventRepository.save(event);
                });
    }

    private void upsertPurchaseOrderEvent(PurchaseOrderEntity purchaseOrder, CalendarEventType eventType,
                                          LocalDate expectedDate, String title, String description,
                                          String updatedBy, Set<String> roleCodes) {
        if (purchaseOrder == null || expectedDate == null) return;
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        CalendarEventEntity event = calendarEventRepository
                .findAllBySourceModuleAndSourceIdAndEventTypeForUpdate(
                        PURCHASE_ORDER_SOURCE, purchaseOrder.getPurchaseOrderNo(), eventType)
                .stream()
                .findFirst()
                .orElseGet(CalendarEventEntity::new);
        event.setTitle(title);
        event.setDescription(description);
        event.setEventType(eventType);
        event.setStatus("ACTIVE");
        event.setSourceModule(PURCHASE_ORDER_SOURCE);
        event.setSourceId(purchaseOrder.getPurchaseOrderNo());
        event.setStartAt(startOfDay(expectedDate));
        event.setEndAt(startOfDay(expectedDate.plusDays(1)));
        event.setAllDay(Boolean.TRUE);
        event.setColorCode(CalendarEventStyleRegistry.resolveColorCode(eventType));
        event.setRemark("สร้างจากกำหนดการของใบสั่งซื้อ");
        event.setActive(Boolean.TRUE);
        event.setUpdatedBy(updatedBy);
        event.setUpdatedDate(now);
        if (event.getCreatedDate() == null) {
            event.setCreatedBy(updatedBy);
            event.setCreatedDate(now);
        }
        event = calendarEventRepository.saveAndFlush(event);
        CalendarEventEntity persistedEvent = event;
        calendarEventAudienceRepository.deleteAllByCalendarEvent_Id(persistedEvent.getId());
        calendarEventAudienceRepository.flush();
        Set<CalendarEventAudienceEntity> audiences = new LinkedHashSet<>();
        for (String roleCode : roleCodes) {
            audiences.add(audience(persistedEvent, AUDIENCE_ROLE, "ROLE:" + roleCode, roleCode, null));
        }
        String salesEmployeeId = purchaseOrder.getSalesOrder() != null
                && purchaseOrder.getSalesOrder().getSales() != null
                ? purchaseOrder.getSalesOrder().getSales().getEmployeeId() : null;
        if (StringUtils.isNotBlank(salesEmployeeId)) {
            userRepository.findByEmployeeEntity_EmployeeId(salesEmployeeId).ifPresent(user ->
                    audiences.add(audience(persistedEvent, AUDIENCE_USER, "USER:" + user.getId(), null, user.getId())));
        }
        calendarEventAudienceRepository.saveAllAndFlush(audiences);
    }

    private CalendarEventAudienceEntity audience(CalendarEventEntity event, String type, String key,
                                                 String roleCode, String userId) {
        CalendarEventAudienceEntity audience = new CalendarEventAudienceEntity();
        audience.setCalendarEvent(event);
        audience.setAudienceType(type);
        audience.setAudienceKey(key);
        audience.setRoleCode(roleCode);
        audience.setUserId(userId);
        return audience;
    }

    private Set<String> joinRoles(Set<String> first, Set<String> second) {
        Set<String> result = new LinkedHashSet<>(first);
        result.addAll(second);
        return result;
    }

    private ZonedDateTime startOfDay(LocalDate date) {
        return date.atStartOfDay(DateUtil.getTimeZone());
    }

    private CalendarEventDto toDto(CalendarEventEntity entity) {
        CalendarEventDto dto = new CalendarEventDto();
        dto.setId(entity.getId());
        dto.setTitle(entity.getTitle());
        dto.setDescription(entity.getDescription());
        dto.setEventType(entity.getEventType());
        dto.setStatus(StringUtils.defaultIfBlank(entity.getStatus(),
                entity.getActive() != null && entity.getActive() ? "ACTIVE" : "INACTIVE"));
        dto.setStart(entity.getStartAt());
        dto.setEnd(entity.getEndAt());
        dto.setAllDay(entity.getAllDay());
        dto.setColorCode(StringUtils.defaultIfBlank(
                entity.getColorCode(),
                CalendarEventStyleRegistry.resolveColorCode(entity.getEventType())
        ));
        dto.setRemark(entity.getRemark());
        dto.setActive(entity.getActive());
        dto.setSourceModule(entity.getSourceModule());
        dto.setSourceId(entity.getSourceId());
        return dto;
    }
}
