package com.nutalig.service;

import com.nutalig.constant.InvoiceStatus;
import com.nutalig.constant.PurchaseOrderPaymentType;
import com.nutalig.constant.SalesOrderPaymentPlanType;
import com.nutalig.constant.SalesOrderPaymentScheduleStatus;
import com.nutalig.entity.InvoiceEntity;
import com.nutalig.entity.InvoicePaymentEntity;
import com.nutalig.entity.SalesOrderEntity;
import com.nutalig.entity.SalesOrderPaymentScheduleEntity;
import com.nutalig.entity.SalesOrderPaymentScheduleDetailEntity;
import com.nutalig.dto.SalesOrderPaymentScheduleDto;
import com.nutalig.controller.salesorder.request.CustomPaymentScheduleRequest;
import com.nutalig.controller.salesorder.request.ReplacePaymentPlanRequest;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.InvoiceRepository;
import com.nutalig.repository.SalesOrderPaymentScheduleRepository;
import com.nutalig.repository.SalesOrderRepository;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.HashMap;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SalesOrderPaymentScheduleService {
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100");

    private final SalesOrderRepository salesOrderRepository;
    private final SalesOrderPaymentScheduleRepository scheduleRepository;
    private final InvoiceRepository invoiceRepository;

    public SalesOrderPaymentScheduleService(
            SalesOrderRepository salesOrderRepository,
            SalesOrderPaymentScheduleRepository scheduleRepository,
            InvoiceRepository invoiceRepository) {
        this.salesOrderRepository = salesOrderRepository;
        this.scheduleRepository = scheduleRepository;
        this.invoiceRepository = invoiceRepository;
    }

    @Transactional(readOnly = true)
    public List<SalesOrderPaymentScheduleDto> getSchedules(String salesOrderNo)
            throws DataNotFoundException {
        if (!salesOrderRepository.existsById(salesOrderNo)) {
            throw new DataNotFoundException("Sales order " + salesOrderNo + " not found.");
        }
        return scheduleRepository.findBySalesOrderSalesOrderNoOrderByInstallmentNoAsc(salesOrderNo)
                .stream().map(this::toDto).toList();
    }

    public void initializeSchedules(SalesOrderEntity salesOrder, ZonedDateTime now) {
        if (salesOrder == null || !salesOrder.getPaymentSchedules().isEmpty()) return;
        String term = salesOrder.getPaymentTerm() != null && salesOrder.getPaymentTerm().getId() != null
                ? salesOrder.getPaymentTerm().getId().getCode()
                : salesOrder.getCustomer() != null && salesOrder.getCustomer().getCustomerPaymentTerm() != null
                && salesOrder.getCustomer().getCustomerPaymentTerm().getId() != null
                ? salesOrder.getCustomer().getCustomerPaymentTerm().getId().getCode() : null;
        List<BigDecimal> percentages = derivePercentages(term);
        BigDecimal allocatedSubTotal = BigDecimal.ZERO;
        BigDecimal allocatedVat = BigDecimal.ZERO;
        BigDecimal total = defaultAmount(salesOrder.getGrandTotal());
        BigDecimal totalVat = defaultAmount(salesOrder.getVat());
        BigDecimal totalSubTotal = total.subtract(totalVat).max(BigDecimal.ZERO);
        for (int index = 0; index < percentages.size(); index++) {
            boolean last = index == percentages.size() - 1;
            BigDecimal percentage = percentages.get(index);
            BigDecimal expectedSubTotal = last
                    ? totalSubTotal.subtract(allocatedSubTotal)
                    : percentageAmount(totalSubTotal, percentage);
            BigDecimal expectedVat = last
                    ? totalVat.subtract(allocatedVat)
                    : percentageAmount(totalVat, percentage);
            BigDecimal expected = expectedSubTotal.add(expectedVat).setScale(5, RoundingMode.HALF_UP);
            SalesOrderPaymentScheduleEntity schedule = new SalesOrderPaymentScheduleEntity();
            schedule.setInstallmentNo(index + 1);
            schedule.setPaymentType(resolvePaymentType(index, percentages.size(), term));
            schedule.setPercentage(percentage.setScale(4, RoundingMode.HALF_UP));
            schedule.setExpectedSubTotal(expectedSubTotal.setScale(5, RoundingMode.HALF_UP));
            schedule.setExpectedVat(expectedVat.setScale(5, RoundingMode.HALF_UP));
            schedule.setExpectedAmount(expected.setScale(5, RoundingMode.HALF_UP));
            schedule.setPaidAmount(BigDecimal.ZERO.setScale(5, RoundingMode.HALF_UP));
            schedule.setOutstandingAmount(expected.setScale(5, RoundingMode.HALF_UP));
            schedule.setStatus(SalesOrderPaymentScheduleStatus.UNINVOICED);
            schedule.setDueDate(salesOrder.getPaymentScheduleDate());
            schedule.setCreatedDate(now);
            schedule.setUpdatedDate(now);
            salesOrder.addPaymentSchedule(schedule);
            allocatedSubTotal = allocatedSubTotal.add(expectedSubTotal);
            allocatedVat = allocatedVat.add(expectedVat);
        }
    }

    @Transactional
    public void replaceSchedulesForPaymentTerm(SalesOrderEntity salesOrder) throws InvalidRequestException {
        if (salesOrder == null) return;
        List<InvoiceEntity> invoices = invoiceRepository
                .findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrder.getSalesOrderNo())
                .stream().filter(this::isActiveInvoice).toList();
        if (!invoices.isEmpty() || salesOrder.getPaymentSchedules().stream()
                .anyMatch(schedule -> defaultAmount(schedule.getPaidAmount()).compareTo(BigDecimal.ZERO) > 0)) {
            throw new InvalidRequestException("Sales order payment term cannot be changed after payment or invoice creation.");
        }
        // Move the old installment numbers out of the unique-key range first.
        // Hibernate may otherwise flush the replacement INSERT before the old
        // orphan rows are deleted, even when deleteAll(...).flush() is called.
        List<SalesOrderPaymentScheduleEntity> oldSchedules = new ArrayList<>(salesOrder.getPaymentSchedules());
        int temporaryInstallmentNo = -1;
        for (SalesOrderPaymentScheduleEntity schedule : oldSchedules) {
            schedule.setInstallmentNo(temporaryInstallmentNo--);
        }
        scheduleRepository.flush();
        scheduleRepository.deleteAll(oldSchedules);
        scheduleRepository.flush();
        salesOrder.getPaymentSchedules().clear();
        salesOrder.setPaymentPlanType(SalesOrderPaymentPlanType.TERM);
        initializeSchedules(salesOrder, ZonedDateTime.now());
    }

    public void recalculateExpectedAmounts(SalesOrderEntity salesOrder) throws InvalidRequestException {
        if (salesOrder == null || salesOrder.getPaymentSchedules().isEmpty()) return;
        List<InvoiceEntity> invoices = invoiceRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrder.getSalesOrderNo())
                .stream().filter(this::isActiveInvoice).toList();
        if (!invoices.isEmpty()) {
            throw new InvalidRequestException("Sales order payment schedule cannot be changed after an invoice is created.");
        }
        List<SalesOrderPaymentScheduleEntity> schedules = salesOrder.getPaymentSchedules().stream()
                .sorted(Comparator.comparing(SalesOrderPaymentScheduleEntity::getInstallmentNo)).toList();
        BigDecimal total = defaultAmount(salesOrder.getGrandTotal());
        BigDecimal totalVat = defaultAmount(salesOrder.getVat());
        BigDecimal totalSubTotal = total.subtract(totalVat).max(BigDecimal.ZERO);
        BigDecimal allocatedSubTotal = BigDecimal.ZERO;
        BigDecimal allocatedVat = BigDecimal.ZERO;
        for (int index = 0; index < schedules.size(); index++) {
            SalesOrderPaymentScheduleEntity schedule = schedules.get(index);
            boolean last = index == schedules.size() - 1;
            BigDecimal expectedSubTotal = last
                    ? totalSubTotal.subtract(allocatedSubTotal)
                    : percentageAmount(totalSubTotal, schedule.getPercentage());
            BigDecimal expectedVat = last
                    ? totalVat.subtract(allocatedVat)
                    : percentageAmount(totalVat, schedule.getPercentage());
            BigDecimal expected = expectedSubTotal.add(expectedVat).setScale(5, RoundingMode.HALF_UP);
            schedule.setExpectedSubTotal(expectedSubTotal.setScale(5, RoundingMode.HALF_UP));
            schedule.setExpectedVat(expectedVat.setScale(5, RoundingMode.HALF_UP));
            schedule.setExpectedAmount(expected.setScale(5, RoundingMode.HALF_UP));
            schedule.setPaidAmount(BigDecimal.ZERO.setScale(5, RoundingMode.HALF_UP));
            schedule.setOutstandingAmount(expected.setScale(5, RoundingMode.HALF_UP));
            schedule.setStatus(SalesOrderPaymentScheduleStatus.UNINVOICED);
            allocatedSubTotal = allocatedSubTotal.add(expectedSubTotal);
            allocatedVat = allocatedVat.add(expectedVat);
        }
    }

    @Transactional
    public void recalculateStatuses(String salesOrderNo) {
        scheduleRepository.findBySalesOrderSalesOrderNoOrderByInstallmentNoAsc(salesOrderNo)
                .forEach(this::recalculateStatus);
    }

    private void recalculateStatus(SalesOrderPaymentScheduleEntity schedule) {
        List<InvoiceEntity> invoices = invoiceRepository.findByPaymentScheduleId(schedule.getId())
                .stream().filter(this::isActiveInvoice).toList();
        if (invoices.isEmpty()) {
            schedule.setPaidAmount(BigDecimal.ZERO.setScale(5, RoundingMode.HALF_UP));
            schedule.setOutstandingAmount(defaultAmount(schedule.getExpectedAmount()).setScale(5, RoundingMode.HALF_UP));
            schedule.setStatus(SalesOrderPaymentScheduleStatus.UNINVOICED);
            return;
        }
        BigDecimal paid = invoices.stream().flatMap(i -> i.getPayments().stream())
                .filter(p -> p.getStatus() == com.nutalig.constant.InvoicePaymentStatus.APPROVE)
                .map(InvoicePaymentEntity::getAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expected = defaultAmount(schedule.getExpectedAmount());
        schedule.setPaidAmount(paid.setScale(5, RoundingMode.HALF_UP));
        schedule.setOutstandingAmount(expected.subtract(paid).max(BigDecimal.ZERO).setScale(5, RoundingMode.HALF_UP));
        schedule.setStatus(paid.signum() <= 0 ? SalesOrderPaymentScheduleStatus.UNPAID
                : paid.compareTo(expected) >= 0 ? SalesOrderPaymentScheduleStatus.PAID
                : SalesOrderPaymentScheduleStatus.PARTIALLY_PAID);
    }

    public SalesOrderPaymentScheduleEntity resolveForInvoice(Long id, String salesOrderNo)
            throws DataNotFoundException, InvalidRequestException {
        SalesOrderPaymentScheduleEntity schedule = scheduleRepository.findById(id)
                .orElseThrow(() -> new DataNotFoundException("Payment schedule " + id + " not found."));
        if (schedule.getSalesOrder() == null || !Objects.equals(schedule.getSalesOrder().getSalesOrderNo(), salesOrderNo)) {
            throw new InvalidRequestException("Payment schedule does not belong to sales order");
        }
        if (invoiceRepository.findByPaymentScheduleId(id).stream().anyMatch(this::isActiveInvoice)) {
            throw new InvalidRequestException("Payment schedule already has an invoice");
        }
        return schedule;
    }

    @Transactional
    public SalesOrderEntity replaceWithCustomPlan(String salesOrderNo, ReplacePaymentPlanRequest request)
            throws DataNotFoundException, InvalidRequestException {
        SalesOrderEntity salesOrder = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        List<SalesOrderPaymentScheduleEntity> current = scheduleRepository
                .findBySalesOrderSalesOrderNoOrderByInstallmentNoAsc(salesOrderNo);
        List<InvoiceEntity> activeInvoices = invoiceRepository
                .findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderNo)
                .stream().filter(this::isActiveInvoice).toList();
        Set<Long> activeInvoiceScheduleIds = activeInvoices.stream()
                .map(InvoiceEntity::getPaymentSchedule)
                .filter(Objects::nonNull)
                .map(SalesOrderPaymentScheduleEntity::getId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        Set<Long> lockedIds = current.stream()
                .filter(s -> activeInvoiceScheduleIds.contains(s.getId()) || defaultAmount(s.getPaidAmount()).signum() > 0)
                .map(SalesOrderPaymentScheduleEntity::getId)
                .collect(java.util.stream.Collectors.toSet());
        Map<Long, CustomPaymentScheduleRequest> requestedById = new java.util.HashMap<>();
        for (CustomPaymentScheduleRequest row : request.getSchedules()) {
            if (row == null || row.getDueDate() == null) {
                throw new InvalidRequestException("Payment schedule due date is required.");
            }
            BigDecimal inputValue = request.getInputMode() == ReplacePaymentPlanRequest.InputMode.PERCENTAGE
                    ? row.getPercentage() : row.getAmount();
            if (request.getInputMode() == ReplacePaymentPlanRequest.InputMode.QUANTITY) {
                validateItemAllocations(row, salesOrder);
            } else if (!lockedIds.contains(row.getId()) && (inputValue == null || inputValue.signum() < 0)) {
                throw new InvalidRequestException("Payment schedule amount or percentage must not be negative.");
            }
            if (row.getId() != null && requestedById.put(row.getId(), row) != null) {
                throw new InvalidRequestException("Duplicate payment schedule id.");
            }
        }
        Map<Long, SalesOrderPaymentScheduleEntity> currentById = current.stream()
                .collect(java.util.stream.Collectors.toMap(SalesOrderPaymentScheduleEntity::getId, s -> s));
        for (Long lockedId : lockedIds) {
            if (!requestedById.containsKey(lockedId)) {
                throw new InvalidRequestException("Locked payment schedule cannot be removed.");
            }
        }
        for (Long id : requestedById.keySet()) {
            if (!currentById.containsKey(id)) throw new InvalidRequestException("Payment schedule does not belong to sales order.");
        }
        List<CustomPaymentScheduleRequest> editableRows = request.getSchedules().stream()
                .filter(row -> row.getId() == null || !lockedIds.contains(row.getId())).toList();
        if (editableRows.isEmpty()) throw new InvalidRequestException("No editable payment schedule remains.");

        BigDecimal lockedAmount = current.stream().filter(s -> lockedIds.contains(s.getId()))
                .map(s -> defaultAmount(s.getExpectedAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remainingAmount = defaultAmount(salesOrder.getGrandTotal()).subtract(lockedAmount);
        if (remainingAmount.signum() < 0) throw new InvalidRequestException("Locked payment schedules exceed sales order total.");
        List<BigDecimal> amounts = new ArrayList<>();
        if (request.getInputMode() == ReplacePaymentPlanRequest.InputMode.PERCENTAGE) {
            BigDecimal totalPercentage = editableRows.stream().map(CustomPaymentScheduleRequest::getPercentage)
                    .map(this::defaultAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (totalPercentage.compareTo(ONE_HUNDRED) != 0) throw new InvalidRequestException("Editable payment percentages must total 100%.");
            BigDecimal allocated = BigDecimal.ZERO;
            for (int i = 0; i < editableRows.size(); i++) {
                BigDecimal amount = i == editableRows.size() - 1 ? remainingAmount.subtract(allocated)
                        : percentageAmount(remainingAmount, defaultAmount(editableRows.get(i).getPercentage()));
                amounts.add(amount.setScale(5, RoundingMode.HALF_UP));
                allocated = allocated.add(amount);
            }
        } else if (request.getInputMode() == ReplacePaymentPlanRequest.InputMode.AMOUNT) {
            BigDecimal totalAmount = editableRows.stream().map(CustomPaymentScheduleRequest::getAmount)
                    .map(this::defaultAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (totalAmount.compareTo(remainingAmount.setScale(5, RoundingMode.HALF_UP)) != 0)
                throw new InvalidRequestException("Editable payment amounts must equal the remaining total.");
            amounts.addAll(editableRows.stream().map(CustomPaymentScheduleRequest::getAmount)
                    .map(this::defaultAmount).map(v -> v.setScale(5, RoundingMode.HALF_UP)).toList());
        } else {
            amounts.addAll(amountsFromQuantities(salesOrder, request.getSchedules(), editableRows, lockedIds, current));
        }
        Set<Long> retainedEditableIds = editableRows.stream().map(CustomPaymentScheduleRequest::getId)
                .filter(Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        List<SalesOrderPaymentScheduleEntity> deleted = current.stream()
                .filter(s -> !lockedIds.contains(s.getId()) && !retainedEditableIds.contains(s.getId())).toList();
        scheduleRepository.deleteAll(deleted);
        scheduleRepository.flush();
        BigDecimal total = defaultAmount(salesOrder.getGrandTotal());
        BigDecimal totalVat = defaultAmount(salesOrder.getVat());
        BigDecimal totalSubTotal = total.subtract(totalVat).max(BigDecimal.ZERO);
        BigDecimal lockedSubTotal = current.stream().filter(s -> lockedIds.contains(s.getId()))
                .map(s -> defaultAmount(s.getExpectedSubTotal())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal lockedVat = current.stream().filter(s -> lockedIds.contains(s.getId()))
                .map(s -> defaultAmount(s.getExpectedVat())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remainingSubTotal = totalSubTotal.subtract(lockedSubTotal);
        BigDecimal remainingVat = totalVat.subtract(lockedVat);
        int editableIndex = 0;
        int installmentNo = 1;
        for (CustomPaymentScheduleRequest row : request.getSchedules()) {
            SalesOrderPaymentScheduleEntity schedule = row.getId() == null ? new SalesOrderPaymentScheduleEntity() : currentById.get(row.getId());
            boolean locked = lockedIds.contains(row.getId());
            if (!locked) {
                BigDecimal amount = amounts.get(editableIndex++);
                BigDecimal ratio = remainingAmount.signum() == 0 ? BigDecimal.ZERO : amount.divide(remainingAmount, 10, RoundingMode.HALF_UP);
                schedule.setExpectedSubTotal(remainingSubTotal.multiply(ratio).setScale(5, RoundingMode.HALF_UP));
                schedule.setExpectedVat(remainingVat.multiply(ratio).setScale(5, RoundingMode.HALF_UP));
                schedule.setExpectedAmount(amount.setScale(5, RoundingMode.HALF_UP));
                schedule.setPercentage(defaultAmount(salesOrder.getGrandTotal()).signum() == 0
                        ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
                        : amount.multiply(ONE_HUNDRED).divide(defaultAmount(salesOrder.getGrandTotal()), 4, RoundingMode.HALF_UP));
                schedule.setPaidAmount(BigDecimal.ZERO.setScale(5, RoundingMode.HALF_UP));
                schedule.setOutstandingAmount(amount.setScale(5, RoundingMode.HALF_UP));
                schedule.setStatus(SalesOrderPaymentScheduleStatus.UNINVOICED);
                schedule.setDueDate(row.getDueDate());
                if (request.getInputMode() == ReplacePaymentPlanRequest.InputMode.QUANTITY) {
                    Set<Long> incomingDetailIds = row.getItemAllocations().stream()
                            .map(CustomPaymentScheduleRequest.PaymentScheduleItemRequest::getSalesOrderDetailId)
                            .collect(java.util.stream.Collectors.toSet());
                    schedule.getItemAllocations().removeIf(allocation ->
                            !incomingDetailIds.contains(allocation.getSalesOrderDetail().getId()));
                    for (CustomPaymentScheduleRequest.PaymentScheduleItemRequest item : row.getItemAllocations()) {
                        SalesOrderPaymentScheduleDetailEntity allocation = schedule.getItemAllocations().stream()
                                .filter(existing -> Objects.equals(existing.getSalesOrderDetail().getId(), item.getSalesOrderDetailId()))
                                .findFirst().orElse(null);
                        if (allocation == null) {
                            allocation = new SalesOrderPaymentScheduleDetailEntity();
                            allocation.setPaymentSchedule(schedule);
                            allocation.setSalesOrderDetail(salesOrder.getItems().stream()
                                    .filter(detail -> Objects.equals(detail.getId(), item.getSalesOrderDetailId()))
                                    .findFirst().orElseThrow());
                            schedule.getItemAllocations().add(allocation);
                        }
                        allocation.setQuantity(defaultAmount(item.getQuantity()).setScale(5, RoundingMode.HALF_UP));
                    }
                }
            }
            if (schedule.getSalesOrder() == null) salesOrder.addPaymentSchedule(schedule);
            schedule.setInstallmentNo(installmentNo++);
            schedule.setPaymentType(resolvePaymentType(schedule.getInstallmentNo() - 1, request.getSchedules().size(), "CUSTOM"));
        }
        salesOrder.setPaymentPlanType(SalesOrderPaymentPlanType.CUSTOM);
        return salesOrderRepository.save(salesOrder);
    }

    private void validateItemAllocations(CustomPaymentScheduleRequest row, SalesOrderEntity salesOrder)
            throws InvalidRequestException {
        if (row.getItemAllocations() == null) {
            throw new InvalidRequestException("Item quantities are required for quantity payment plans.");
        }
        Set<Long> detailIds = new HashSet<>();
        Set<Long> orderDetailIds = salesOrder.getItems().stream().map(com.nutalig.entity.SalesOrderDetailEntity::getId)
                .collect(java.util.stream.Collectors.toSet());
        for (CustomPaymentScheduleRequest.PaymentScheduleItemRequest item : row.getItemAllocations()) {
            if (item == null || item.getSalesOrderDetailId() == null || item.getQuantity() == null
                    || item.getQuantity().signum() < 0 || !detailIds.add(item.getSalesOrderDetailId())
                    || !orderDetailIds.contains(item.getSalesOrderDetailId())) {
                throw new InvalidRequestException("Invalid item quantity allocation.");
            }
        }
    }

    private List<BigDecimal> amountsFromQuantities(
            SalesOrderEntity salesOrder,
            List<CustomPaymentScheduleRequest> allRows,
            List<CustomPaymentScheduleRequest> editableRows,
            Set<Long> lockedIds,
            List<SalesOrderPaymentScheduleEntity> current) throws InvalidRequestException {
        Map<Long, BigDecimal> allocatedByDetail = new HashMap<>();
        for (CustomPaymentScheduleRequest row : allRows) {
            if (row.getItemAllocations() == null) {
                if (lockedIds.contains(row.getId())) {
                    throw new InvalidRequestException("Locked payment schedules need item quantities before using quantity mode.");
                }
                continue;
            }
            for (CustomPaymentScheduleRequest.PaymentScheduleItemRequest item : row.getItemAllocations()) {
                allocatedByDetail.merge(item.getSalesOrderDetailId(), defaultAmount(item.getQuantity()), BigDecimal::add);
            }
        }
        BigDecimal remainingItemValue = BigDecimal.ZERO;
        for (com.nutalig.entity.SalesOrderDetailEntity detail : salesOrder.getItems()) {
            BigDecimal ordered = defaultAmount(detail.getQuantity());
            BigDecimal allocated = allocatedByDetail.getOrDefault(detail.getId(), BigDecimal.ZERO);
            if (allocated.compareTo(ordered) != 0) {
                throw new InvalidRequestException("Allocated quantity must equal ordered quantity for every item.");
            }
        }
        // Use the value represented by editable allocations. When all ordered
        // quantities are allocated, ordered - allocated is zero by design.
        for (CustomPaymentScheduleRequest row : editableRows) {
            for (CustomPaymentScheduleRequest.PaymentScheduleItemRequest item : row.getItemAllocations()) {
                com.nutalig.entity.SalesOrderDetailEntity detail = salesOrder.getItems().stream()
                        .filter(d -> Objects.equals(d.getId(), item.getSalesOrderDetailId())).findFirst().orElseThrow();
                BigDecimal ordered = defaultAmount(detail.getQuantity());
                if (ordered.signum() > 0) {
                    remainingItemValue = remainingItemValue.add(lineAmount(detail)
                            .multiply(defaultAmount(item.getQuantity())).divide(ordered, 10, RoundingMode.HALF_UP));
                }
            }
        }
        BigDecimal lockedAmount = current.stream().filter(s -> lockedIds.contains(s.getId()))
                .map(s -> defaultAmount(s.getExpectedAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal remainingAmount = defaultAmount(salesOrder.getGrandTotal()).subtract(lockedAmount);
        if (remainingItemValue.signum() == 0 && remainingAmount.signum() > 0) {
            throw new InvalidRequestException("Cannot calculate payment amount from item quantities.");
        }
        BigDecimal allocatedValue = BigDecimal.ZERO;
        List<BigDecimal> result = new ArrayList<>();
        for (int index = 0; index < editableRows.size(); index++) {
            CustomPaymentScheduleRequest row = editableRows.get(index);
            BigDecimal itemValue = BigDecimal.ZERO;
            for (CustomPaymentScheduleRequest.PaymentScheduleItemRequest item : row.getItemAllocations()) {
                com.nutalig.entity.SalesOrderDetailEntity detail = salesOrder.getItems().stream()
                        .filter(d -> Objects.equals(d.getId(), item.getSalesOrderDetailId())).findFirst().orElseThrow();
                BigDecimal ordered = defaultAmount(detail.getQuantity());
                if (ordered.signum() > 0) itemValue = itemValue.add(lineAmount(detail)
                        .multiply(defaultAmount(item.getQuantity())).divide(ordered, 10, RoundingMode.HALF_UP));
            }
            BigDecimal amount = index == editableRows.size() - 1 ? remainingAmount.subtract(allocatedValue)
                    : remainingAmount.multiply(itemValue).divide(remainingItemValue, 5, RoundingMode.HALF_UP);
            result.add(amount.setScale(5, RoundingMode.HALF_UP));
            allocatedValue = allocatedValue.add(amount);
        }
        return result;
    }

    private BigDecimal lineAmount(com.nutalig.entity.SalesOrderDetailEntity detail) {
        if (detail.getAmount() != null) return detail.getAmount();
        return defaultAmount(detail.getUnitPrice()).multiply(defaultAmount(detail.getQuantity()));
    }

    List<BigDecimal> derivePercentages(String paymentTermCode) {
        String normalized = StringUtils.trimToEmpty(paymentTermCode).toUpperCase(Locale.ROOT);
        if (!normalized.startsWith("DEP")) return List.of(ONE_HUNDRED);

        Matcher matcher = NUMBER_PATTERN.matcher(normalized);
        List<BigDecimal> percentages = new ArrayList<>();
        BigDecimal runningTotal = BigDecimal.ZERO;
        while (matcher.find()) {
            BigDecimal percentage = new BigDecimal(matcher.group());
            if (percentage.compareTo(BigDecimal.ZERO) <= 0) continue;
            percentages.add(percentage);
            runningTotal = runningTotal.add(percentage);
            if (runningTotal.compareTo(ONE_HUNDRED) >= 0) break;
        }
        if (percentages.isEmpty()) return List.of(ONE_HUNDRED);

        BigDecimal total = percentages.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (percentages.size() == 1 && total.compareTo(ONE_HUNDRED) < 0) {
            percentages.add(ONE_HUNDRED.subtract(total));
            return percentages;
        }
        return total.compareTo(ONE_HUNDRED) == 0 ? percentages : List.of(ONE_HUNDRED);
    }

    private PurchaseOrderPaymentType resolvePaymentType(int index, int size, String term) {
        if (size == 1) return StringUtils.startsWithIgnoreCase(StringUtils.trimToEmpty(term), "DEP")
                ? PurchaseOrderPaymentType.DEPOSIT : PurchaseOrderPaymentType.BALANCE;
        return index == 0 ? PurchaseOrderPaymentType.DEPOSIT
                : index == size - 1 ? PurchaseOrderPaymentType.BALANCE : PurchaseOrderPaymentType.INSTALLMENT;
    }

    private SalesOrderPaymentScheduleDto toDto(SalesOrderPaymentScheduleEntity entity) {
        SalesOrderPaymentScheduleDto dto = new SalesOrderPaymentScheduleDto();
        dto.setId(entity.getId());
        dto.setSalesOrderNo(entity.getSalesOrder().getSalesOrderNo());
        dto.setInstallmentNo(entity.getInstallmentNo());
        dto.setInstallmentCount(entity.getSalesOrder().getPaymentSchedules().size());
        dto.setPaymentType(entity.getPaymentType());
        dto.setPercentage(entity.getPercentage());
        dto.setExpectedSubTotal(entity.getExpectedSubTotal());
        dto.setExpectedVat(entity.getExpectedVat());
        dto.setExpectedAmount(entity.getExpectedAmount());
        dto.setPaidAmount(entity.getPaidAmount());
        dto.setOutstandingAmount(entity.getOutstandingAmount());
        dto.setStatus(entity.getStatus());
        dto.setDueDate(entity.getDueDate());
        dto.setItemAllocations(entity.getItemAllocations().stream().map(item -> {
            SalesOrderPaymentScheduleDto.ItemAllocationDto allocation = new SalesOrderPaymentScheduleDto.ItemAllocationDto();
            allocation.setSalesOrderDetailId(item.getSalesOrderDetail().getId());
            allocation.setQuantity(item.getQuantity());
            return allocation;
        }).toList());
        invoiceRepository.findByPaymentScheduleId(entity.getId()).stream().filter(this::isActiveInvoice)
                .findFirst().ifPresent(i -> dto.setInvoiceNo(i.getInvoiceNo()));
        return dto;
    }

    private boolean isActiveInvoice(InvoiceEntity invoice) {
        return invoice != null && !List.of(InvoiceStatus.DRAFT, InvoiceStatus.CANCELLED, InvoiceStatus.VOID).contains(invoice.getStatus());
    }

    private BigDecimal percentageAmount(BigDecimal total, BigDecimal percentage) {
        return total.multiply(percentage).divide(ONE_HUNDRED, 5, RoundingMode.HALF_UP);
    }

    private BigDecimal defaultAmount(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
}
