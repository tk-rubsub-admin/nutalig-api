package com.nutalig.service;

import com.nutalig.constant.Currency;
import com.nutalig.constant.*;
import com.nutalig.config.LineConfiguration;
import com.nutalig.controller.file.response.UploadFileResponse;
import com.nutalig.controller.purchaseorder.request.CreatePurchaseOrderRequest;
import com.nutalig.controller.purchaseorder.request.CompletePurchaseOrderProductionRequest;
import com.nutalig.controller.purchaseorder.request.UpdatePurchaseOrderDeliveryTransitRequest;
import com.nutalig.controller.purchaseorder.request.SearchPurchaseOrderRequest;
import com.nutalig.controller.purchaseorder.request.UpdatePurchaseOrderDetailRequest;
import com.nutalig.controller.purchaseorder.request.UpdatePurchaseOrderRequest;
import com.nutalig.controller.purchaseorder.request.UpdatePurchaseOrderDeliveryRequest;
import com.nutalig.controller.purchaseorder.request.PurchaseOrderDetailComponentRequest;
import com.nutalig.controller.request.DocumentRequest;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;
import com.nutalig.dto.*;
import com.nutalig.dto.document.DownloadDocumentDto;
import com.nutalig.dto.document.PurchaseOrderDocumentDto;
import com.nutalig.dto.document.PurchaseOrderItemDocumentDto;
import com.nutalig.entity.*;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.mapper.SupplierMapper;
import com.nutalig.mapper.PurchaseOrderDeliveryMapper;
import com.nutalig.mapper.CustomerMapper;
import com.nutalig.mapper.SystemConfigMapper;
import com.nutalig.mapper.UserMapper;
import com.nutalig.repository.*;
import com.nutalig.utils.DateUtil;
import com.nutalig.utils.DocumentStatusResolver;
import com.nutalig.utils.PdfMergeUtil;
import com.nutalig.utils.RfqAttachmentUtil;
import com.nutalig.utils.ShippingMethodUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URL;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

import static com.nutalig.constant.BusinessConstant.DocumentPrefix.PURCHASE_ORDER_PREFIX;
import static com.nutalig.repository.specification.PurchaseOrderSpecification.*;
import static com.nutalig.utils.ShippingMethodUtil.getShippingMethodLabel;
import static com.nutalig.utils.EmployeeDisplayNameUtil.format;
import static java.time.ZonedDateTime.now;

@Slf4j
@Service
@RequiredArgsConstructor
public class PurchaseOrderService {

    private static final String PURCHASE_ORDER_PREPARE_DOC_DATE_CODE = "PREPARE_DOC_DATE";

    private final GeneratedIdSequenceService generatedIdSequenceService;
    private final FileStorageService fileStorageService;
    private final PurchaseOrderAttachmentRepository purchaseOrderAttachmentRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final RequestPriceDetailRepository requestPriceDetailRepository;
    private final SalesOrderRepository salesOrderRepository;
    private final SupplierRepository supplierRepository;
    private final SupplierShippingRepository supplierShippingRepository;
    private final SupplierShippingRouteRepository supplierShippingRouteRepository;
    private final UserRepository userRepository;
    private final SupplierMapper supplierMapper;
    private final CustomerMapper customerMapper;
    private final SystemConfigMapper systemConfigMapper;
    private final UserMapper userMapper;
    private final ActivityHistoryService activityHistoryService;
    private final SystemConfigService systemConfigService;
    private final ReportService reportService;
    private final PurchaseOrderCbmService purchaseOrderCbmService;
    private final PurchaseOrderPaymentService purchaseOrderPaymentService;
    private final PurchaseOrderPaymentScheduleService purchaseOrderPaymentScheduleService;
    private final RfqSupplierQuoteTierRepository rfqSupplierQuoteTierRepository;
    private final PurchaseOrderMilestoneService purchaseOrderMilestoneService;
    private final CalendarEventService calendarEventService;
    private final PurchaseOrderStatusService purchaseOrderStatusService;
    private final ProcurementNotificationService procurementNotificationService;
    private final SalesOrderItemShippingService salesOrderItemShippingService;
    private final PurchaseOrderDeliveryRepository purchaseOrderDeliveryRepository;
    private final PurchaseOrderDeliveryAttachmentRepository purchaseOrderDeliveryAttachmentRepository;
    private final ShippingContainerLoadRepository shippingContainerLoadRepository;
    private final LineMessageService lineMessageService;
    private final LineConfiguration lineConfiguration;

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderEntity createPurchaseOrder(CreatePurchaseOrderRequest request, List<MultipartFile> attachments, String userId)
            throws Exception {
        validateCreateRequest(request, attachments);

        SalesOrderEntity salesOrder = salesOrderRepository.findById(request.getSalesOrderNo())
                .orElseThrow(() -> new DataNotFoundException("Sales order " + request.getSalesOrderNo() + " not found."));
        if (salesOrder.getStatus() == SalesOrderStatus.CANCELLED) {
            throw new InvalidRequestException("Cancelled sales order cannot create a purchase order");
        }
        SupplierEntity supplier = supplierRepository.findById(request.getSupplierId())
                .orElseThrow(() -> new DataNotFoundException("Supplier " + request.getSupplierId() + " not found."));
        SupplierShippingEntity supplierShipping = supplierShippingRepository
                .findByIdAndActiveTrue(request.getSupplierShippingId())
                .orElseThrow(() -> new DataNotFoundException(
                        "Supplier shipping " + request.getSupplierShippingId() + " not found."
                ));
        if (request.getSupplierShippingRouteId() == null) {
            throw new InvalidRequestException("supplierShippingRouteId is required");
        }
        SupplierShippingRouteEntity supplierShippingRoute = supplierShipping.getRoutes().stream()
                .filter(route -> Objects.equals(route.getId(), request.getSupplierShippingRouteId()))
                .filter(route -> Boolean.TRUE.equals(route.getActive()))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException(
                        "Supplier shipping route does not belong to the selected supplier shipping"));
        String shippingMethod = StringUtils.upperCase(StringUtils.defaultIfBlank(
                StringUtils.trimToNull(request.getShippingMethodSnapshot()), supplierShipping.getShippingMethod().name()
        ), Locale.ROOT);
        if (!ShippingMethodUtil.matchesSupplierShipping(shippingMethod, supplierShipping)) {
            throw new InvalidRequestException("Supplier Shipping does not match the selected shipping method and mode");
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        if (salesOrder.getStatus() != SalesOrderStatus.READY_FOR_PO
                && salesOrder.getStatus() != SalesOrderStatus.IN_PROGRESS) {
            throw new InvalidRequestException("Sales order is not ready for purchase order creation");
        }

        List<CreatePurchaseOrderRequest.Item> manualItems = getManualCreateItems(request.getItems());
        SalesOrderItemShippingService.Selection selection = request.getSalesOrderDetailIds() == null ? null
                : request.getSalesOrderDetailIds().isEmpty() && !manualItems.isEmpty()
                ? new SalesOrderItemShippingService.Selection(List.of(), Map.of())
                : salesOrderItemShippingService.selectItems(salesOrder.getItems(), request.getSalesOrderDetailIds(),
                supplier.getId(), shippingMethod);
        List<SalesOrderDetailEntity> sourceItems = selection != null ? selection.items() : salesOrder.getItems().stream()
                .filter(item -> item.getSupplier() != null && StringUtils.equals(item.getSupplier().getId(), supplier.getId()))
                .filter(item -> StringUtils.containsIgnoreCase(item.getShippingMethod(), supplierShipping.getShippingMethod().name()))
                .sorted(Comparator.comparing(item -> Optional.ofNullable(item.getLineNo()).orElse(0)))
                .toList();
        if (sourceItems.isEmpty() && manualItems.isEmpty()) {
            throw new InvalidRequestException("No sales order items found for selected supplier shipping");
        }

        Map<Long, CreatePurchaseOrderRequest.Item> requestedItemsBySalesOrderDetailId =
                getRequestedCreateItems(sourceItems, request.getItems());

        Currency currency = null;
        for (SalesOrderDetailEntity item : sourceItems) {
            CreatePurchaseOrderRequest.Item requestedItem = requestedItemsBySalesOrderDetailId.get(item.getId());
            Currency itemCurrency = requestedItem == null || requestedItem.getSupplierCurrency() == null
                    ? item.getSupplierCurrency()
                    : requestedItem.getSupplierCurrency();

            if (currency == null) {
                currency = itemCurrency;
            } else if (currency != itemCurrency) {
                throw new InvalidRequestException("All selected items must use the same supplier currency");
            }
        }
        for (CreatePurchaseOrderRequest.Item item : manualItems) {
            Currency itemCurrency = item.getSupplierCurrency() == null ? currency : item.getSupplierCurrency();
            if (itemCurrency == null) {
                throw new InvalidRequestException("item.supplierCurrency is required");
            }
            if (currency == null) {
                currency = itemCurrency;
            } else if (currency != itemCurrency) {
                throw new InvalidRequestException("All selected items must use the same supplier currency");
            }
        }

        LocalDate docDate = request.getDocDate() != null
                ? request.getDocDate()
                : LocalDate.now(DateUtil.getTimeZone());
        String poMonth = resolvePoMonth(sourceItems);
        ZonedDateTime now = now(DateUtil.getTimeZone());

        PurchaseOrderEntity entity = new PurchaseOrderEntity();
        entity.setPurchaseOrderNo(generatePurchaseOrderNo());
        entity.setSalesOrder(salesOrder);
        entity.setPoMonth(poMonth);
        entity.setSupplier(supplier);
        entity.setSupplierShipping(supplierShipping);
        entity.setPaymentTerm(resolveSupplierPaymentTerm(request.getPaymentTerm()));
        entity.setDocDate(docDate);
        entity.setProductionLeadTimeDay(request.getProductionLeadTimeDay());
        entity.setShippingLeadTimeDay(request.getShippingLeadTimeDay());
        entity.setStatus(PurchaseOrderStatus.CREATED);
        entity.setCurrency(currency);
        entity.setRemark(StringUtils.trimToNull(request.getRemark()));
        entity.setLateStartReason(StringUtils.trimToNull(request.getLateStartReason()));
        entity.setRevNo(0);
        entity.setSupplierNameSnapshot(supplier.getSupplierName());
        String supplierContactNumber = resolveSupplierContactNumber(supplier);
        entity.setSupplierAddressSnapshot(snapshotOrDefault(
                request.getSupplierAddressSnapshot(),
                resolveSupplierAddressSnapshot(supplier)
        ));
        entity.setSupplierContactSnapshot(snapshotOrDefault(
                request.getSupplierContactSnapshot(),
                resolveSupplierContactName(supplier)
        ));
        entity.setSupplierPhoneSnapshot(snapshotOrDefault(request.getSupplierContactNoSnapshot(), supplierContactNumber));
        entity.setSupplierContactNoSnapshot(snapshotOrDefault(request.getSupplierContactNoSnapshot(), supplierContactNumber));
        entity.setShippingMethodSnapshot(shippingMethod);
        entity.setCarCodeSnapshot(StringUtils.trimToNull(supplierShipping.getCarCode()));
        entity.setContainerSizeSnapshot(StringUtils.trimToNull(request.getContainerSizeSnapshot()));
        entity.setSupplierShippingRouteIdSnapshot(supplierShippingRoute.getId());
        entity.setSupplierShippingRouteCodeSnapshot(supplierShippingRoute.getShippingRoute() == null
                ? null : StringUtils.trimToNull(supplierShippingRoute.getShippingRoute().getRouteCode()));
        entity.setSupplierShippingRouteOriginSnapshot(supplierShippingRoute.getShippingRoute() == null
                || supplierShippingRoute.getShippingRoute().getOriginLocation() == null
                ? null : StringUtils.trimToNull(supplierShippingRoute.getShippingRoute().getOriginLocation().getName()));
        entity.setSupplierShippingRouteDestinationSnapshot(supplierShippingRoute.getShippingRoute() == null
                || supplierShippingRoute.getShippingRoute().getDestinationLocation() == null
                ? null : StringUtils.trimToNull(supplierShippingRoute.getShippingRoute().getDestinationLocation().getName()));
        entity.setCreatedBy(user);
        entity.setUpdatedBy(user);
        entity.setCreatedDate(now);
        entity.setUpdatedDate(now);

        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal subTotalThb = BigDecimal.ZERO;
        int lineNo = 1;
        for (SalesOrderDetailEntity sourceItem : sourceItems) {
            CreatePurchaseOrderRequest.Item requestedItem = requestedItemsBySalesOrderDetailId.get(sourceItem.getId());
            PurchaseOrderDetailEntity detail = new PurchaseOrderDetailEntity();
            detail.setSalesOrderDetail(sourceItem);
            detail.setLineNo(lineNo++);
            detail.setName(StringUtils.defaultIfBlank(requestedItem == null ? null : requestedItem.getName(), sourceItem.getName()));
            detail.setType(sourceItem.getType());
            detail.setCapacity(sourceItem.getCapacity());
            detail.setSize(sourceItem.getSize());
            detail.setSpec(StringUtils.defaultIfBlank(requestedItem == null ? null : requestedItem.getSpec(), sourceItem.getSpec()));
            detail.setQuantity(requestedItem == null || requestedItem.getQuantity() == null
                    ? defaultIfNull(sourceItem.getQuantity())
                    : requestedItem.getQuantity());
            detail.setLineType(resolvePurchaseOrderLineType(
                    requestedItem == null ? null : requestedItem.getLineType(),
                    sourceItem.getLineType(),
                    detail.getName()
            ));
            applySupplierQuoteTierCost(detail, sourceItem.getSupplierQuoteTierId(),
                    sourceItem.getSupplierCurrency(), sourceItem.getSupplierUnitPrice(),
                    sourceItem.getSupplierShippingCost(), sourceItem.getSupplierTotalUnitCost(),
                    requestedItem == null ? null : requestedItem.getSupplierUnitPrice());

            BigDecimal amountSupplierCurrency = detail.getSupplierTotalUnitCost()
                    .multiply(detail.getQuantity())
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal amountThb = amountSupplierCurrency;

            detail.setAmountSupplierCurrency(amountSupplierCurrency);
            detail.setAmountThb(amountThb);
            detail.setImageUrl(sourceItem.getImageUrl());
            detail.setRfqDetailId(sourceItem.getRfqDetailId());
            detail.setRfqTierId(sourceItem.getRfqTierId());
            detail.setRfqTierSplitId(sourceItem.getRfqTierSplitId());
            detail.setQuotationDetailId(sourceItem.getQuotationDetailId());
            detail.setShippingMethod(selection == null ? sourceItem.getShippingMethod()
                    : selection.shippingMethods().get(sourceItem.getId()));
            detail.setSupplierQuoteTierId(sourceItem.getSupplierQuoteTierId());
            purchaseOrderCbmService.snapshotFromSupplierQuote(detail);
            if (requestedItem != null && requestedItem.getComponents() != null) {
                replaceComponents(detail, requestedItem.getComponents());
            } else {
                snapshotComponentsFromSupplierQuote(detail);
            }
            entity.addItem(detail);

            subTotal = subTotal.add(amountSupplierCurrency);
            subTotalThb = subTotalThb.add(amountThb);
        }
        for (CreatePurchaseOrderRequest.Item requestedItem : manualItems) {
            PurchaseOrderDetailEntity detail = new PurchaseOrderDetailEntity();
            detail.setLineNo(lineNo++);
            detail.setName(StringUtils.trimToEmpty(requestedItem.getName()));
            detail.setSpec(StringUtils.trimToEmpty(requestedItem.getSpec()));
            detail.setQuantity(defaultIfNull(requestedItem.getQuantity()));
            detail.setLineType(resolvePurchaseOrderLineType(
                    requestedItem.getLineType(), null, detail.getName()));
            detail.setSupplierCurrency(requestedItem.getSupplierCurrency() == null ? currency : requestedItem.getSupplierCurrency());
            detail.setSupplierUnitPrice(defaultIfNull(requestedItem.getSupplierUnitPrice()));
            detail.setSupplierShippingCost(defaultIfNull(requestedItem.getSupplierShippingCost()));
            detail.setSupplierTotalUnitCost(calculateSupplierTotalUnitCost(
                    detail, detail.getSupplierUnitPrice(), detail.getSupplierShippingCost(), null));

            BigDecimal amountSupplierCurrency = detail.getSupplierTotalUnitCost()
                    .multiply(detail.getQuantity())
                    .setScale(2, RoundingMode.HALF_UP);
            detail.setAmountSupplierCurrency(amountSupplierCurrency);
            detail.setAmountThb(amountSupplierCurrency);
            detail.setShippingMethod(supplierShipping.getShippingMethod().name());
            if (requestedItem.getComponents() != null) {
                replaceComponents(detail, requestedItem.getComponents());
            }
            entity.addItem(detail);

            subTotal = subTotal.add(amountSupplierCurrency);
            subTotalThb = subTotalThb.add(amountSupplierCurrency);
        }

        entity.setSubTotal(subTotal.setScale(2, RoundingMode.HALF_UP));
        entity.setSubTotalThb(subTotalThb.setScale(2, RoundingMode.HALF_UP));
        entity.setGrandTotal(entity.getSubTotal());
        entity.setGrandTotalThb(entity.getSubTotalThb());
        purchaseOrderPaymentService.initializePaymentSummary(entity);
        purchaseOrderPaymentScheduleService.initializeSchedules(entity, now);
        purchaseOrderCbmService.recalculateTotal(entity);
        attachFiles(entity, attachments, PurchaseOrderAttachmentDocumentType.OTHER, user, now);

        // PurchaseOrder uses an assigned String ID, so save() delegates to EntityManager.merge().
        // Always continue with the managed instance returned by save(); reusing the original
        // instance would merge transient child schedules again and insert duplicate installments.
        entity = purchaseOrderRepository.save(entity);
        purchaseOrderMilestoneService.initializeMilestones(entity, userId);
        recordCreatePurchaseOrderActivity(entity, userId);
        PurchaseOrderPaymentScheduleEntity firstInstallment = entity.getPaymentSchedules().stream()
                .filter(schedule -> Objects.equals(schedule.getInstallmentNo(), 1))
                .findFirst()
                .orElse(null);
        if (firstInstallment != null
                && firstInstallment.getStatus() == PurchaseOrderPaymentScheduleStatus.AWAITING_PAYMENT_SETUP) {
            notifyAccountingAdminsOfFirstInstallmentAfterCommit(
                    entity.getPurchaseOrderNo(),
                    StringUtils.defaultIfBlank(entity.getSupplierNameSnapshot(), supplier.getSupplierName()),
                    firstInstallment.getInstallmentNo(),
                    entity.getCurrency().name(),
                    firstInstallment.getExpectedAmount()
            );
        }

        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now);

        salesOrder.setStatus(SalesOrderStatus.IN_PROGRESS);
        salesOrder.setProcurementStatus(ProcurementStatus.PO_CREATED);
        salesOrder.setUpdatedBy(user);
        salesOrder.setUpdatedDate(now);
        recordSalesOrderProcurementCreatedActivity(salesOrder, entity, userId);

        return entity;
    }

    private void notifyAccountingAdminsOfFirstInstallmentAfterCommit(
            String purchaseOrderNo,
            String supplierName,
            Integer installmentNo,
            String currency,
            BigDecimal installmentAmount
    ) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            log.warn("Skip first installment notification for PO {} because no transaction synchronization is active",
                    purchaseOrderNo);
            return;
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    sendAccountingAdminPaymentScheduleCard(
                            purchaseOrderNo,
                            supplierName,
                            installmentNo,
                            currency,
                            installmentAmount
                    );
                } catch (Exception exception) {
                    log.warn("Cannot send first installment notifications to accounting for PO {}",
                            purchaseOrderNo, exception);
                }
            }
        });
    }

    @Transactional(readOnly = true)
    public void notifySuperAdminsOfPaymentSchedule(String purchaseOrderNo, Long scheduleId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        PurchaseOrderPaymentScheduleEntity schedule = purchaseOrder.getPaymentSchedules().stream()
                .filter(item -> Objects.equals(item.getId(), scheduleId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException(
                        "Payment schedule " + scheduleId + " not found for purchase order " + purchaseOrderNo + "."));
        if (schedule.getStatus() != PurchaseOrderPaymentScheduleStatus.AWAITING_PAYMENT_SETUP) {
            throw new InvalidRequestException("Only payment schedules awaiting payment can be notified.");
        }
        try {
            sendPaymentScheduleCardToUsers(
                    getActiveSuperAdmins(),
                    purchaseOrder.getPurchaseOrderNo(),
                    StringUtils.defaultIfBlank(purchaseOrder.getSupplierNameSnapshot(),
                            purchaseOrder.getSupplier() != null ? purchaseOrder.getSupplier().getSupplierName() : null),
                    schedule.getInstallmentNo(),
                    purchaseOrder.getCurrency().name(),
                    schedule.getExpectedAmount(),
                    "SUPER_ADMIN",
                    purchaseOrder.getPurchaseOrderNo() + " มีงวดที่ "
                            + schedule.getInstallmentNo() + " รอโอนชำระ",
                    "PO รอโอนชำระ"
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot send payment schedule notification for PO " + purchaseOrderNo,
                    exception);
        }
    }

    @Transactional(readOnly = true)
    public void notifyAccountingAdminsOfPaymentSchedule(String purchaseOrderNo, Long scheduleId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        PurchaseOrderPaymentScheduleEntity schedule = purchaseOrder.getPaymentSchedules().stream()
                .filter(item -> Objects.equals(item.getId(), scheduleId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException(
                        "Payment schedule " + scheduleId + " not found for purchase order " + purchaseOrderNo + "."));
        if (schedule.getStatus() != PurchaseOrderPaymentScheduleStatus.AWAITING_PAYMENT_SETUP) {
            throw new InvalidRequestException("Only payment schedules awaiting payment can be confirmed.");
        }

        List<UserEntity> accountingAdmins = getActiveAccountingAdmins();
        try {
            sendPaymentScheduleCardToUsers(
                    accountingAdmins,
                    purchaseOrder.getPurchaseOrderNo(),
                    StringUtils.defaultIfBlank(purchaseOrder.getSupplierNameSnapshot(),
                            purchaseOrder.getSupplier() != null ? purchaseOrder.getSupplier().getSupplierName() : null),
                    schedule.getInstallmentNo(),
                    purchaseOrder.getCurrency().name(),
                    schedule.getExpectedAmount(),
                    "ACCOUNTING_ADMIN",
                    purchaseOrder.getPurchaseOrderNo() + " มีงวดที่ "
                            + schedule.getInstallmentNo() + " รอตั้งจ่าย",
                    "PO รอตั้งจ่าย"
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot send payment schedule notification to accounting for PO "
                    + purchaseOrderNo, exception);
        }
    }

    @Transactional(readOnly = true)
    public void notifyAccountingAdminsForSavePayment(String purchaseOrderNo, Long scheduleId)
            throws DataNotFoundException {
        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        PurchaseOrderPaymentScheduleEntity schedule = purchaseOrder.getPaymentSchedules().stream()
                .filter(item -> Objects.equals(item.getId(), scheduleId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException(
                        "Payment schedule " + scheduleId + " not found for purchase order " + purchaseOrderNo + "."));

        List<UserEntity> accountingAdmins = getActiveAccountingAdmins();
        try {
            sendPaymentScheduleCardToUsers(
                    accountingAdmins,
                    purchaseOrder.getPurchaseOrderNo(),
                    StringUtils.defaultIfBlank(purchaseOrder.getSupplierNameSnapshot(),
                            purchaseOrder.getSupplier() != null ? purchaseOrder.getSupplier().getSupplierName() : null),
                    schedule.getInstallmentNo(),
                    purchaseOrder.getCurrency().name(),
                    schedule.getExpectedAmount(),
                    "ACCOUNTING_ADMIN",
                    purchaseOrder.getPurchaseOrderNo() + " มีงวดที่ "
                            + schedule.getInstallmentNo() + " รอบันทึกการชำระเงิน",
                    "PO รอบันทึกการชำระเงิน"
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot send payment schedule notification to accounting for PO "
                    + purchaseOrderNo, exception);
        }
    }

    private void sendAccountingAdminPaymentScheduleCard(
            String purchaseOrderNo,
            String supplierName,
            Integer installmentNo,
            String currency,
            BigDecimal installmentAmount
    ) throws Exception {
        sendPaymentScheduleCardToUsers(
                getActiveAccountingAdmins(),
                purchaseOrderNo,
                supplierName,
                installmentNo,
                currency,
                installmentAmount,
                "ACCOUNTING_ADMIN",
                "PO " + purchaseOrderNo + " มีงวดที่ " + installmentNo + " รอตั้งจ่าย",
                "PO รอตั้งจ่าย"
        );
    }

    private List<UserEntity> getActiveAccountingAdmins() {
        return userRepository.findAllWithEmployeePosition().stream()
                .filter(user -> Status.ACTIVE.equals(user.getStatus()))
                .filter(user -> StringUtils.isNotBlank(user.getLineUserId()))
                .filter(user -> user.getEmployeeEntity() != null
                        && user.getEmployeeEntity().getPosition() != null
                        && user.getEmployeeEntity().getPosition().getId() != null
                        && "ACCOUNTING_ADMIN".equals(user.getEmployeeEntity().getPosition().getId().getCode()))
                .toList();
    }

    private List<UserEntity> getActiveSuperAdmins() {
        return userRepository.findByRoleIn(List.of(RoleCode.SUPER_ADMIN.name()))
                .stream()
                .filter(user -> Status.ACTIVE.equals(user.getStatus()))
                .filter(user -> StringUtils.isNotBlank(user.getLineUserId()))
                .toList();
    }

    private void sendPaymentScheduleCardToUsers(
            List<UserEntity> recipients,
            String purchaseOrderNo,
            String supplierName,
            Integer installmentNo,
            String currency,
            BigDecimal installmentAmount,
            String recipientType,
            String altText,
            String cardTitle
    ) throws Exception {
        if (recipients.isEmpty()) {
            throw new IllegalStateException("No active " + recipientType + " users with LINE binding found");
        }
        URI loginSuccessUri = URI.create(lineConfiguration.getLoginSuccessUrl());
        String detailUrl = UriComponentsBuilder
                .fromUriString(loginSuccessUri.getScheme() + "://" + loginSuccessUri.getAuthority())
                .pathSegment("purchase-order", purchaseOrderNo)
                .queryParam("tab", "payment")
                .build()
                .toUriString();
        String detail = "เลขที่ PO: " + purchaseOrderNo
                + "\nSupplier: " + StringUtils.defaultIfBlank(supplierName, "-")
                + "\nงวดที่ " + installmentNo + ": "
                + installmentAmount.stripTrailingZeros().toPlainString() + " " + currency
                + "\nสถานะ: รอตั้งจ่าย";

        int sentCount = 0;
        Exception lastException = null;
        for (UserEntity recipient : recipients) {
            try {
                lineMessageService.sendNotificationCard(
                        recipient.getId(),
                        altText,
                        cardTitle,
                        detail,
                        detailUrl
                );
                sentCount++;
            } catch (Exception exception) {
                lastException = exception;
                log.warn("Cannot send payment schedule notification to {} {} for PO {}",
                        recipientType, recipient.getId(), purchaseOrderNo, exception);
            }
        }
        if (sentCount == 0) {
            throw new IllegalStateException("Unable to deliver notification to any " + recipientType, lastException);
        }
    }

    @Transactional(readOnly = true)
    public PurchaseOrderDto getPurchaseOrderById(String purchaseOrderNo) throws DataNotFoundException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        return mapToDto(entity);
    }

    @Transactional(readOnly = true)
    public void notifySalesProductionStarted(String purchaseOrderNo)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException(
                        "Purchase order " + purchaseOrderNo + " not found."));
        purchaseOrderMilestoneService.notifySalesProductionStarted(entity);
    }

    @Transactional(readOnly = true)
    public DownloadDocumentDto getPurchaseOrderDocumentById(String purchaseOrderNo, DocumentRequest documentRequest) throws Exception {
        PurchaseOrderEntity purchaseOrderEntity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));

        String fileName = purchaseOrderEntity.getPurchaseOrderNo();
        if (documentRequest.getFormat().equals(ExportFileFormat.PDF)) {
            List<byte[]> pdfBytesList = new ArrayList<>();

            if (documentRequest.getIsOriginal()) {
                pdfBytesList.add((byte[]) reportService.getPurchaseOrderDocument(
                        buildPurchaseOrderDocumentDto(purchaseOrderEntity, Boolean.FALSE),
                        documentRequest.getFormat()
                ));
            }
            if (documentRequest.getIsCopy()) {
                pdfBytesList.add((byte[]) reportService.getPurchaseOrderDocument(
                        buildPurchaseOrderDocumentDto(purchaseOrderEntity, Boolean.TRUE),
                        documentRequest.getFormat()
                ));
            }

            byte[] mergedPdf = PdfMergeUtil.merge(pdfBytesList);
            return new DownloadDocumentDto(
                    fileName,
                    documentRequest.getFormat(),
                    List.of(new DownloadDocumentDto.FileItem(
                            fileName + "." + documentRequest.getFormat(),
                            Base64.getEncoder().encodeToString(mergedPdf),
                            "application/pdf"
                    ))
            );
        } else if (documentRequest.getFormat().equals(ExportFileFormat.JPG)) {
            List<byte[]> pages = new ArrayList<>();

            if (documentRequest.getIsOriginal()) {
                List<byte[]> originalPages = (List<byte[]>) reportService.getPurchaseOrderDocument(
                        buildPurchaseOrderDocumentDto(purchaseOrderEntity, Boolean.FALSE),
                        documentRequest.getFormat()
                );
                pages.addAll(originalPages);
            }
            if (documentRequest.getIsCopy()) {
                List<byte[]> copyPages = (List<byte[]>) reportService.getPurchaseOrderDocument(
                        buildPurchaseOrderDocumentDto(purchaseOrderEntity, Boolean.TRUE),
                        documentRequest.getFormat()
                );
                pages.addAll(copyPages);
            }
            List<DownloadDocumentDto.FileItem> files = new ArrayList<>();
            for (int i = 0; i < pages.size(); i++) {
                String pageFileName = fileName + "_page_" + (i + 1) + "." + documentRequest.getFormat();
                files.add(new DownloadDocumentDto.FileItem(
                        pageFileName,
                        Base64.getEncoder().encodeToString(pages.get(i)),
                        "image/jpeg"
                ));
            }
            return new DownloadDocumentDto(fileName, documentRequest.getFormat(), files);
        }

        return null;
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto updatePurchaseOrder(String purchaseOrderNo, UpdatePurchaseOrderRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        if (entity.getStatus() == PurchaseOrderStatus.CANCELLED
                || entity.getStatus() == PurchaseOrderStatus.CLOSED) {
            throw new InvalidRequestException("Purchase order cannot be edited in status " + entity.getStatus());
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        Integer oldRevNo = entity.getRevNo();
        Map<String, Object> before = buildPurchaseOrderSnapshot(entity);
        boolean paymentTermChanged = false;

        if (request.getDocDate() != null) {
            entity.setDocDate(request.getDocDate());
        }
        entity.setProductionLeadTimeDay(request.getProductionLeadTimeDay());
        entity.setShippingLeadTimeDay(request.getShippingLeadTimeDay());
        if (request.getPaymentTerm() != null) {
            SystemConfigEntity requestedPaymentTerm = resolveSupplierPaymentTerm(request.getPaymentTerm());
            String currentPaymentTerm = entity.getPaymentTerm() != null && entity.getPaymentTerm().getId() != null
                    ? entity.getPaymentTerm().getId().getCode() : null;
            String requestedPaymentTermCode = requestedPaymentTerm == null || requestedPaymentTerm.getId() == null
                    ? null : requestedPaymentTerm.getId().getCode();
            paymentTermChanged = !Objects.equals(currentPaymentTerm, requestedPaymentTermCode);
            if (paymentTermChanged) {
                entity.setPaymentTerm(requestedPaymentTerm);
            }
        }
        if (request.getRemark() != null) {
            entity.setRemark(StringUtils.trimToNull(request.getRemark()));
        }
        if (request.getLateStartReason() != null) {
            entity.setLateStartReason(StringUtils.trimToNull(request.getLateStartReason()));
        }
        if (request.getItems() != null && !request.getItems().isEmpty()) {
            replacePurchaseOrderItems(entity, request.getItems());
        }

//        recalculateTotals(entity);
//        purchaseOrderPaymentService.validateAndRecalculateAfterOrderTotalChange(entity);
//        if (paymentTermChanged) {
//            purchaseOrderPaymentScheduleService.replaceSchedulesForPaymentTerm(entity);
//        }
        entity.setRevNo(defaultRevNo(oldRevNo) + 1);
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now(DateUtil.getTimeZone()));

        purchaseOrderRepository.save(entity);
        recordUpdatePurchaseOrderActivity(entity, userId, before);

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto startRun(String purchaseOrderNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        return startRun(purchaseOrderNo, userId, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto startRun(String purchaseOrderNo, String userId, String lateStartReason)
            throws DataNotFoundException, InvalidRequestException {
        return startRun(purchaseOrderNo, userId, lateStartReason, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto startRun(String purchaseOrderNo, String userId, String lateStartReason,
                                     String startRunOverrideReason)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));

        if (entity.getStatus() == PurchaseOrderStatus.PRODUCTION_RUNNING) {
            return mapToDto(entity);
        }
        if (entity.getStatus() == PurchaseOrderStatus.CANCELLED || entity.getStatus() == PurchaseOrderStatus.CLOSED) {
            throw new InvalidRequestException("Purchase order cannot start run in status " + entity.getStatus());
        }

        boolean lateStart = isLateStart(entity);
        if (lateStart && StringUtils.isBlank(lateStartReason)) {
            throw new InvalidRequestException("lateStartReason is required when starting a late purchase order");
        }

        boolean hasExpectedStatus = entity.getStatus() == PurchaseOrderStatus.AWAITING_START_RUN;
        boolean hasApprovedFirstPayment = entity.getPayments().stream()
                .anyMatch(payment -> Objects.equals(payment.getInstallmentNo(), 1)
                        && payment.getStatus() == PurchaseOrderPaymentStatus.APPROVED);
        PurchaseOrderPaymentScheduleEntity firstSchedule = entity.getPaymentSchedules().stream()
                .filter(schedule -> Objects.equals(schedule.getInstallmentNo(), 1))
                .findFirst()
                .orElse(null);
        boolean firstInstallmentPartiallyPaid = firstSchedule != null
                && firstSchedule.getStatus() == PurchaseOrderPaymentScheduleStatus.PARTIALLY_PAID;
        boolean overrideStart = !hasExpectedStatus || !hasApprovedFirstPayment || firstInstallmentPartiallyPaid;
        if (overrideStart && StringUtils.isBlank(startRunOverrideReason)) {
            throw new InvalidRequestException("startRunOverrideReason is required when overriding purchase order start conditions");
        }
        String normalizedOverrideReason = overrideStart ? StringUtils.trimToNull(startRunOverrideReason) : null;
        if (StringUtils.length(normalizedOverrideReason) > 2000) {
            throw new InvalidRequestException("startRunOverrideReason must not exceed 2000 characters");
        }

        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        PurchaseOrderStatus previousStatus = entity.getStatus();
        entity.setStatus(PurchaseOrderStatus.JOB_STARTED);
        entity.setStartRunOverrideReason(normalizedOverrideReason);
        if (lateStart) {
            entity.setLateStartReason(StringUtils.trimToNull(lateStartReason));
        }

        ZonedDateTime actualAt = now();
        LocalDate actualDate = actualAt.toLocalDate();
        LocalDate expectedEnd = actualDate.plusDays(Math.max(0,
                Optional.ofNullable(entity.getProductionLeadTimeDay()).orElse(0)));

        if (expectedEnd.isBefore(actualDate)) {
            throw new InvalidRequestException("plannedDate cannot be before the production start date.");
        }

        entity.setProductionExpectedEndDate(expectedEnd);
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now(DateUtil.getTimeZone()));
        purchaseOrderRepository.saveAndFlush(entity);
        purchaseOrderMilestoneService.markJobStarted(entity, userId);
        calendarEventService.upsertPurchaseOrderProductionEvent(entity, expectedEnd, userId);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("purchaseOrderNo", purchaseOrderNo);
        detail.put("previousStatus", previousStatus != null ? previousStatus.name() : null);
        detail.put("status", PurchaseOrderStatus.JOB_STARTED.name());
        detail.put("installmentNo", firstSchedule == null ? null : firstSchedule.getInstallmentNo());
        detail.put("scheduleId", firstSchedule == null ? null : firstSchedule.getId());
        detail.put("paidAmount", firstSchedule == null ? null : firstSchedule.getPaidAmount());
        detail.put("firstInstallmentStatus", firstSchedule == null ? null : firstSchedule.getStatus());
        detail.put("lateStart", lateStart);
        detail.put("lateStartReason", entity.getLateStartReason());
        detail.put("overrideStart", overrideStart);
        detail.put("hasExpectedStatus", hasExpectedStatus);
        detail.put("hasApprovedFirstPayment", hasApprovedFirstPayment);
        detail.put("firstInstallmentPartiallyPaid", firstInstallmentPartiallyPaid);
        detail.put("startRunOverrideReason", entity.getStartRunOverrideReason());
        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                purchaseOrderNo,
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.API,
                "เริ่มรันงานใบสั่งซื้อเลขที่ " + purchaseOrderNo,
                detail
        );
        return mapToDto(entity);
    }

    @Transactional(readOnly = true)
    public boolean isLateStart(String purchaseOrderNo) throws DataNotFoundException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        return isLateStart(entity);
    }

    private boolean isLateStart(PurchaseOrderEntity entity) {
        if (entity.getDocDate() == null) {
            return false;
        }
        LocalDate cutoffDate = entity.getDocDate().plusDays(resolvePurchaseOrderDueDateDays());
        return LocalDate.now(DateUtil.getTimeZone()).isAfter(cutoffDate);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto cancelPurchaseOrder(String purchaseOrderNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        if (entity.getStatus() == PurchaseOrderStatus.CANCELLED) {
            throw new InvalidRequestException("Purchase order is already cancelled");
        }
        if (entity.getStatus() == PurchaseOrderStatus.CLOSED) {
            throw new InvalidRequestException("Closed purchase order cannot be cancelled");
        }
        boolean hasCommittedPayment = entity.getPayments().stream().anyMatch(payment ->
                payment.getStatus() == PurchaseOrderPaymentStatus.PENDING
                        || payment.getStatus() == PurchaseOrderPaymentStatus.APPROVED
        );
        if (hasCommittedPayment) {
            throw new InvalidRequestException(
                    "Purchase order with pending or approved payments cannot be cancelled. Reject or void the payments first."
            );
        }

        PurchaseOrderStatus beforeStatus = entity.getStatus();
        ProcurementStatus beforeProcurementStatus = entity.getSalesOrder() != null
                ? entity.getSalesOrder().getProcurementStatus()
                : null;
        ZonedDateTime now = now(DateUtil.getTimeZone());

        entity.setStatus(PurchaseOrderStatus.CANCELLED);
        entity.setRevNo(defaultRevNo(entity.getRevNo()) + 1);
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now);

        if (entity.getSalesOrder() != null && shouldRestoreSalesOrderProcurementStatus(entity)) {
            entity.getSalesOrder().setStatus(SalesOrderStatus.READY_FOR_PO);
            entity.getSalesOrder().setProcurementStatus(ProcurementStatus.READY_FOR_PO);
            entity.getSalesOrder().setUpdatedBy(user);
            entity.getSalesOrder().setUpdatedDate(now);
            procurementNotificationService.notifyReadyForPurchaseOrder(
                    entity.getSalesOrder(), ProcurementStatus.READY_FOR_PO);
        }

        purchaseOrderRepository.save(entity);
        purchaseOrderMilestoneService.cancelRemaining(entity, userId);
        calendarEventService.deactivatePurchaseOrderEvent(entity, CalendarEventType.PO_PRODUCTION_DUE, userId);
        calendarEventService.deactivatePurchaseOrderEvent(entity, CalendarEventType.PO_WAREHOUSE_ARRIVAL, userId);

        recordPurchaseOrderStatusChangeActivity(
                entity,
                userId,
                beforeStatus,
                entity.getStatus(),
                "ยกเลิกใบสั่งซื้อเลขที่ " + entity.getPurchaseOrderNo()
        );
        if (entity.getSalesOrder() != null && beforeProcurementStatus != entity.getSalesOrder().getProcurementStatus()) {
            recordSalesOrderProcurementStatusChangeActivity(
                    entity.getSalesOrder(),
                    entity,
                    userId,
                    beforeProcurementStatus,
                    entity.getSalesOrder().getProcurementStatus(),
                    "ยกเลิก Purchase Order เลขที่ " + entity.getPurchaseOrderNo()
            );
        }

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto closePurchaseOrder(String purchaseOrderNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        if (entity.getStatus() == PurchaseOrderStatus.CLOSED) {
            throw new InvalidRequestException("Purchase order is already closed");
        }
        if (entity.getStatus() == PurchaseOrderStatus.CANCELLED) {
            throw new InvalidRequestException("Cancelled purchase order cannot be closed");
        }

        PurchaseOrderStatus beforeStatus = entity.getStatus();
        entity.setStatus(PurchaseOrderStatus.CLOSED);
        entity.setRevNo(defaultRevNo(entity.getRevNo()) + 1);
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now(DateUtil.getTimeZone()));

        purchaseOrderRepository.save(entity);
        calendarEventService.deactivatePurchaseOrderEvent(entity, CalendarEventType.PO_PRODUCTION_DUE, userId);
        calendarEventService.deactivatePurchaseOrderEvent(entity, CalendarEventType.PO_WAREHOUSE_ARRIVAL, userId);

        recordPurchaseOrderStatusChangeActivity(
                entity,
                userId,
                beforeStatus,
                entity.getStatus(),
                "ปิดใบสั่งซื้อเลขที่ " + entity.getPurchaseOrderNo()
        );

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto addAttachments(
            String purchaseOrderNo,
            List<MultipartFile> attachments,
            PurchaseOrderAttachmentDocumentType documentType,
            String userId
    )
            throws Exception {
        if (attachments == null || attachments.isEmpty()) {
            throw new InvalidRequestException("Attachments are required");
        }

        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        ZonedDateTime now = now(DateUtil.getTimeZone());
        PurchaseOrderAttachmentDocumentType resolvedDocumentType = Optional.ofNullable(documentType)
                .orElse(PurchaseOrderAttachmentDocumentType.OTHER);
        attachFiles(entity, attachments, resolvedDocumentType, user, now);

        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now);
        purchaseOrderRepository.save(entity);

        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                entity.getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "เพิ่มไฟล์แนบของใบสั่งซื้อเลขที่ " + entity.getPurchaseOrderNo(),
                Map.of(
                        "documentType", resolvedDocumentType.name(),
                        "attachmentCount", attachments.size()
                )
        );

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto deleteAttachment(String purchaseOrderNo, Long attachmentId, String userId)
            throws DataNotFoundException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        PurchaseOrderAttachmentEntity attachment = purchaseOrderAttachmentRepository
                .findByIdAndPurchaseOrderPurchaseOrderNoAndActiveTrue(attachmentId, purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order attachment " + attachmentId + " not found."));

        attachment.setActive(Boolean.FALSE);
        attachment.setUpdatedBy(user);
        attachment.setUpdatedDate(now(DateUtil.getTimeZone()));
        purchaseOrderAttachmentRepository.save(attachment);

        Map<String, Object> activityDetail = new LinkedHashMap<>();
        activityDetail.put("attachmentId", attachment.getId());
        activityDetail.put("fileName", attachment.getFileName());
        activityDetail.put("originalFileName", attachment.getOriginalFileName());
        activityDetail.put("documentType", Optional.ofNullable(attachment.getDocumentType())
                .orElse(PurchaseOrderAttachmentDocumentType.OTHER));
        activityDetail.put("purchaseOrderPaymentId", attachment.getPurchaseOrderPayment() == null
                ? null
                : attachment.getPurchaseOrderPayment().getId());

        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                entity.getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "ลบไฟล์แนบของใบสั่งซื้อเลขที่ " + entity.getPurchaseOrderNo(),
                activityDetail
        );

        return mapToDto(entity);
    }

    @Transactional(readOnly = true)
    public List<PurchaseOrderDeliveryAttachmentDto> getDeliveryAttachments(
            String purchaseOrderNo, Long deliveryId
    ) throws DataNotFoundException, InvalidRequestException {
        findDelivery(purchaseOrderNo, deliveryId);
        return purchaseOrderDeliveryAttachmentRepository
                .findByDeliveryIdAndActiveTrueOrderByUploadedAtAscIdAsc(deliveryId)
                .stream()
                .map(this::mapDeliveryAttachment)
                .toList();
    }

    @Transactional(readOnly = true)
    public PurchaseOrderDeliveryDto getDelivery(String purchaseOrderNo, Long deliveryId)
            throws DataNotFoundException, InvalidRequestException {
        return PurchaseOrderDeliveryMapper.toDto(findDelivery(purchaseOrderNo, deliveryId), userRepository);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<PurchaseOrderDeliveryAttachmentDto> addDeliveryAttachment(
            String purchaseOrderNo,
            Long deliveryId,
            MultipartFile file,
            PurchaseOrderDeliveryAttachmentSection deliverySection,
            String userId
    ) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new InvalidRequestException("Attachment file is required");
        }
        if (deliverySection == null) {
            throw new InvalidRequestException("deliverySection is required");
        }

        PurchaseOrderDeliveryEntity delivery = findDelivery(purchaseOrderNo, deliveryId);
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        UploadFileResponse upload = fileStorageService.uploadFile(file);

        PurchaseOrderDeliveryAttachmentEntity attachment = new PurchaseOrderDeliveryAttachmentEntity();
        attachment.setDelivery(delivery);
        attachment.setFileName(upload.getFileName());
        attachment.setFileUrl(upload.getUrl());
        attachment.setDeliverySection(deliverySection);
        attachment.setUploadedBy(user);
        attachment.setUploadedAt(now(DateUtil.getTimeZone()));
        attachment.setActive(Boolean.TRUE);
        delivery.addAttachment(attachment);
        purchaseOrderDeliveryAttachmentRepository.save(attachment);

        return getDeliveryAttachments(purchaseOrderNo, deliveryId);
    }

    @Transactional(rollbackFor = Exception.class)
    public List<PurchaseOrderDeliveryAttachmentDto> deleteDeliveryAttachment(
            String purchaseOrderNo, Long deliveryId, Long attachmentId, String userId
    ) throws DataNotFoundException, InvalidRequestException {
        findDelivery(purchaseOrderNo, deliveryId);
        userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        PurchaseOrderDeliveryAttachmentEntity attachment = purchaseOrderDeliveryAttachmentRepository
                .findByIdAndDeliveryIdAndActiveTrue(attachmentId, deliveryId)
                .orElseThrow(() -> new DataNotFoundException(
                        "Purchase order delivery attachment " + attachmentId + " not found."));
        attachment.setActive(Boolean.FALSE);
        purchaseOrderDeliveryAttachmentRepository.save(attachment);
        return getDeliveryAttachments(purchaseOrderNo, deliveryId);
    }

    private PurchaseOrderDeliveryEntity findDelivery(String purchaseOrderNo, Long deliveryId)
            throws DataNotFoundException, InvalidRequestException {
        if (deliveryId == null) {
            throw new InvalidRequestException("deliveryId is required");
        }
        purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        PurchaseOrderDeliveryEntity delivery = purchaseOrderDeliveryRepository.findById(deliveryId)
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery " + deliveryId + " not found."));
        if (!purchaseOrderNo.equals(delivery.getPurchaseOrder().getPurchaseOrderNo())) {
            throw new InvalidRequestException("Delivery does not belong to this purchase order.");
        }
        return delivery;
    }

    private PurchaseOrderDeliveryAttachmentDto mapDeliveryAttachment(
            PurchaseOrderDeliveryAttachmentEntity attachment
    ) {
        PurchaseOrderDeliveryAttachmentDto dto = new PurchaseOrderDeliveryAttachmentDto();
        dto.setId(attachment.getId());
        dto.setDeliveryId(attachment.getDelivery().getId());
        dto.setFileName(attachment.getFileName());
        dto.setFileUrl(attachment.getFileUrl());
        dto.setDeliverySection(attachment.getDeliverySection());
        dto.setUploadedBy(attachment.getUploadedBy() == null ? null : attachment.getUploadedBy().getId());
        dto.setUploadedAt(attachment.getUploadedAt());
        return dto;
    }

    @Transactional(readOnly = true)
    public Pageable<PurchaseOrderDto> searchPurchaseOrders(SearchPurchaseOrderRequest request, PageableRequest pageableRequest) {
        SearchPurchaseOrderRequest criteria = Optional.ofNullable(request).orElseGet(SearchPurchaseOrderRequest::new);
        if (pageableRequest.getSortBy() == null || pageableRequest.getSortDirection() == null) {
            pageableRequest.setSortBy("docDate");
            pageableRequest.setSortDirection(Sort.Direction.DESC);
        }

        Page<PurchaseOrderDto> page = purchaseOrderRepository
                .findAll(buildSearchCriteria(criteria), pageableRequest.build())
                .map(this::mapToDto);

        Pageable<PurchaseOrderDto> response = new Pageable<>();
        response.setRecords(page.getContent());
        response.setPagination(Pagination.build(page));
        return response;
    }

    @Transactional(readOnly = true)
    public List<PurchaseOrderProductionCalendarDto> getProductionCalendar(
            String userId, LocalDate start, LocalDate end
    ) throws DataNotFoundException {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        String role = user.getUserRoleEntity() != null ? user.getUserRoleEntity().getRoleCode() : null;
        boolean unrestricted = Set.of("SUPER_ADMIN", "ADMIN", "SALES_MANAGER", "PROCUREMENT", "PROCUREMENT_MANAGER", "PROCUREMENT_ADMIN", "PROCUREMENT_MANAGE")
                .contains(role);
        String salesId = null;
        if (!unrestricted && StringUtils.equals(role, "SALES")) {
            salesId = user.getEmployeeEntity() != null ? user.getEmployeeEntity().getEmployeeId() : null;
            if (StringUtils.isBlank(salesId)) return List.of();
        } else if (!unrestricted) {
            return List.of();
        }

        LocalDate rangeStart = start != null ? start : LocalDate.now(DateUtil.getTimeZone()).minusMonths(1);
        LocalDate rangeEnd = end != null ? end : LocalDate.now(DateUtil.getTimeZone()).plusMonths(2);
        Specification<PurchaseOrderEntity> criteria = Specification.<PurchaseOrderEntity>where(null)
                .and(salesIdEqual(salesId));
        return purchaseOrderRepository.findAll(criteria).stream()
                .filter(po -> po.getProductionExpectedEndDate() != null)
                .filter(po -> !po.getProductionExpectedEndDate().isBefore(rangeStart)
                        && !po.getProductionExpectedEndDate().isAfter(rangeEnd))
                .map(this::toProductionCalendarDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public PurchaseOrderTimelineDto getProductionTimeline(String purchaseOrderNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findById(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(entity, userId);
        return toProductionTimelineDto(entity);
    }

    @Transactional(readOnly = true)
    public List<PurchaseOrderTimelineDto> getProductionTimelinesBySalesOrder(String salesOrderNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        if (!salesOrderRepository.existsById(salesOrderNo)) {
            throw new DataNotFoundException("Sales order " + salesOrderNo + " not found.");
        }
        List<PurchaseOrderEntity> purchaseOrders =
                purchaseOrderRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderNo);
        for (PurchaseOrderEntity purchaseOrder : purchaseOrders) {
            validateProductionVisibility(purchaseOrder, userId);
        }
        return purchaseOrders.stream().map(this::toProductionTimelineDto).toList();
    }

    private PurchaseOrderTimelineDto toProductionTimelineDto(PurchaseOrderEntity entity) {
        PurchaseOrderTimelineDto result = new PurchaseOrderTimelineDto();
        result.setPurchaseOrderNo(entity.getPurchaseOrderNo());
        result.setPurchaseOrderStatus(entity.getStatus());
        result.setSupplierName(StringUtils.defaultIfBlank(entity.getSupplierNameSnapshot(),
                entity.getSupplier() != null ? entity.getSupplier().getSupplierName() : null));
        result.setCustomer(entity.getSalesOrder() != null
                ? customerMapper.toDto(entity.getSalesOrder().getCustomer()) : null);
        result.setProductionLeadTimeDay(entity.getProductionLeadTimeDay());
        result.setProductionStartedDate(entity.getProductionStartedDate());
        result.setProductionExpectedEndDate(entity.getProductionExpectedEndDate());
        result.setProductionCompletedDate(entity.getProductionCompletedDate());
        result.setOverdue(isProductionOverdue(entity));
        result.setEvents(purchaseOrderMilestoneService.getTimelineEvents(entity));
        result.setDeliveries(entity.getDeliveries().stream()
                .map(delivery -> {
                    PurchaseOrderTimelineDto.Delivery dto = new PurchaseOrderTimelineDto.Delivery();
                    dto.setId(delivery.getId());
                    dto.setDeliveryNo(delivery.getDeliveryNo());
                    dto.setStatus(delivery.getStatus());
                    dto.setShippedAt(delivery.getShippedAt());
                    dto.setInTransitDate(delivery.getInTransitDate());
                    dto.setExpectedWarehouseDate(delivery.getExpectedWarehouseDate());
                    dto.setReceivedAt(delivery.getReceivedAt());
                    return dto;
                })
                .toList());
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto completeProduction(
            String purchaseOrderNo,
            CompletePurchaseOrderProductionRequest request,
            String userId
    )
            throws DataNotFoundException, InvalidRequestException {
        if (request == null || request.getDelivery() == null) {
            throw new InvalidRequestException("Purchase order delivery details are required.");
        }
        PurchaseOrderEntity entity = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(entity, userId);
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        boolean allQuantitiesDelivered = saveProductionCompletionDelivery(
                entity, request.getDelivery(), request.getNote(), userId);
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now(DateUtil.getTimeZone()));
        if (allQuantitiesDelivered) {
            purchaseOrderMilestoneService.completeMilestone(
                    entity,
                    PurchaseOrderMilestoneCode.PRODUCTION_COMPLETED,
                    null,
                    request.getNote(),
                    userId
            );
        }
        purchaseOrderStatusService.refresh(entity);
        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto reserveDelivery(
            String purchaseOrderNo,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(purchaseOrder, userId);
        if (purchaseOrder.getStatus() == PurchaseOrderStatus.CANCELLED
                || purchaseOrder.getStatus() == PurchaseOrderStatus.CLOSED) {
            throw new InvalidRequestException("ไม่สามารถจองเที่ยวส่งของใบสั่งซื้อที่ปิดหรือยกเลิกแล้วได้");
        }

        SupplierShippingEntity supplierShipping = purchaseOrder.getSupplierShipping();
        SupplierShippingRouteEntity supplierShippingRoute = null;
        if (supplierShipping != null && purchaseOrder.getSupplierShippingRouteIdSnapshot() != null) {
            supplierShippingRoute = supplierShipping.getRoutes().stream()
                    .filter(route -> Boolean.TRUE.equals(route.getActive()))
                    .filter(route -> Objects.equals(route.getId(), purchaseOrder.getSupplierShippingRouteIdSnapshot()))
                    .findFirst()
                    .orElse(null);
        }

        PurchaseOrderDeliveryEntity delivery = new PurchaseOrderDeliveryEntity();
        delivery.setPurchaseOrder(purchaseOrder);
        delivery.setDeliveryNo(String.format(Locale.ROOT, "%s-D%03d", purchaseOrderNo,
                purchaseOrderDeliveryRepository.countByPurchaseOrder_PurchaseOrderNo(purchaseOrderNo) + 1));
        delivery.setSupplierShipping(supplierShipping);
        delivery.setSupplierShippingRoute(supplierShippingRoute);
        delivery.setShippingMethod(StringUtils.upperCase(StringUtils.trimToNull(
                StringUtils.defaultIfBlank(purchaseOrder.getShippingMethodSnapshot(),
                        supplierShipping != null && supplierShipping.getShippingMethod() != null
                                ? supplierShipping.getShippingMethod().name() : null)), Locale.ROOT));
        delivery.setShippingLocationNameSnapshot(deliveryLocationSnapshot(null, supplierShippingRoute));
        delivery.setStatus(PurchaseOrderDeliveryStatus.DRAFT);
        delivery.setCreatedBy(userId);
        delivery.setUpdatedBy(userId);
        int sortOrder = 0;
        for (PurchaseOrderDetailEntity orderItem : purchaseOrder.getItems()) {
            if (orderItem.getLineType() != null
                    && !com.nutalig.constant.OrderLineType.PRODUCT.equals(orderItem.getLineType())) {
                continue;
            }
            for (PurchaseOrderDetailComponentEntity component : orderItem.getComponents()) {
                PurchaseOrderDeliveryDetailEntity detail = new PurchaseOrderDeliveryDetailEntity();
                detail.setPurchaseOrderDetail(orderItem);
                detail.setPurchaseOrderDetailComponent(component);
                detail.setProductNameSnapshot(orderItem.getName());
                detail.setComponentNameSnapshot(component.getComponentName());
                detail.setQuantity(BigDecimal.ZERO);
                detail.setSortOrder(sortOrder++);
                delivery.addDetail(detail);
            }
        }
        purchaseOrderDeliveryRepository.save(delivery);
        purchaseOrderStatusService.refresh(purchaseOrder);
        return mapToDto(purchaseOrder);
    }

    @Transactional(rollbackFor = Exception.class, isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public PurchaseOrderDto markDeliveryInTransit(
            String purchaseOrderNo,
            Long deliveryId,
            UpdatePurchaseOrderDeliveryTransitRequest request,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        if (request == null || StringUtils.isBlank(request.getTrackingNumber())) {
            throw new InvalidRequestException("Tracking number and in-transit date are required.");
        }
        if (request.getInTransitDate() == null) {
            throw new InvalidRequestException("In-transit date is required.");
        }
        String trackingNumber = request.getTrackingNumber().trim();
        if (trackingNumber.length() > 255) {
            throw new InvalidRequestException("Tracking number must not exceed 255 characters.");
        }

        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(purchaseOrder, userId);
        PurchaseOrderDeliveryEntity delivery = purchaseOrderDeliveryRepository.findAllByIdForUpdate(List.of(deliveryId)).stream()
                .findFirst().orElseThrow(() -> new DataNotFoundException("Purchase order delivery " + deliveryId + " not found."));
        if (!purchaseOrderNo.equals(delivery.getPurchaseOrder().getPurchaseOrderNo())) {
            throw new InvalidRequestException("Delivery does not belong to this purchase order.");
        }
        if (shippingContainerLoadRepository.existsByDelivery_IdAndActiveTrue(deliveryId)) {
            throw new InvalidRequestException("เที่ยวส่งนี้มีรายการจัดตู้แล้ว กรุณาอัปเดตสถานะผ่านตู้คอนเทนเนอร์");
        }
        if (delivery.getStatus() != PurchaseOrderDeliveryStatus.HANDED_OVER_TO_CARRIER) {
            throw new InvalidRequestException("Only deliveries handed over to the carrier can be marked in transit.");
        }
        if (delivery.getShippedAt() != null
                && request.getInTransitDate().isBefore(delivery.getShippedAt().toLocalDate())) {
            throw new InvalidRequestException("In-transit date cannot be before the shipped date.");
        }

        delivery.setTrackingNumber(trackingNumber);
        delivery.setInTransitDate(request.getInTransitDate());
        delivery.setStatus(PurchaseOrderDeliveryStatus.IN_TRANSIT);
        delivery.setUpdatedBy(userId);
        delivery.setUpdatedDate(now(DateUtil.getTimeZone()));
        purchaseOrderDeliveryRepository.save(delivery);
        purchaseOrderMilestoneService.notifySalesDeliveryInTransitSafely(purchaseOrder, delivery);
        purchaseOrderStatusService.refresh(purchaseOrder);
        calendarEventService.syncPurchaseOrderWarehouseEvent(purchaseOrder, userId);
        return mapToDto(purchaseOrder);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto updateDelivery(
            String purchaseOrderNo,
            Long deliveryId,
            UpdatePurchaseOrderDeliveryRequest request,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        if (request == null || request.getExpectedWarehouseDate() == null
                || request.getDetails() == null || request.getDetails().isEmpty()) {
            throw new InvalidRequestException("Delivery update details are required.");
        }
        PurchaseOrderEntity purchaseOrder = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(purchaseOrder, userId);
        PurchaseOrderDeliveryEntity delivery = purchaseOrderDeliveryRepository.findAllByIdForUpdate(List.of(deliveryId))
                .stream().findFirst()
                .orElseThrow(() -> new DataNotFoundException("Purchase order delivery " + deliveryId + " not found."));
        if (!purchaseOrderNo.equals(delivery.getPurchaseOrder().getPurchaseOrderNo())) {
            throw new InvalidRequestException("Delivery does not belong to this purchase order.");
        }
        if (delivery.getStatus() != PurchaseOrderDeliveryStatus.HANDED_OVER_TO_CARRIER) {
            throw new InvalidRequestException("Only deliveries handed over to the carrier can be edited.");
        }
        if (shippingContainerLoadRepository.existsByDelivery_IdAndActiveTrue(deliveryId)) {
            throw new InvalidRequestException("เที่ยวส่งนี้มีรายการจัดตู้แล้ว ไม่สามารถแก้ไขได้");
        }
        if (delivery.getShippedAt() != null
                && request.getExpectedWarehouseDate().isBefore(delivery.getShippedAt().toLocalDate())) {
            throw new InvalidRequestException("Expected warehouse date cannot be before the shipped date.");
        }

        SupplierShippingEntity supplierShipping = purchaseOrder.getSupplierShipping();
        if (supplierShipping == null) {
            throw new InvalidRequestException("ไม่พบขนส่งของใบสั่งซื้อ");
        }
        SupplierShippingRouteEntity supplierShippingRoute = resolveDeliveryRoute(
                supplierShipping, request.getSupplierShippingRouteId());
        String shippingMethod = resolveDeliveryShippingMethod(
                purchaseOrder, supplierShippingRoute, request.getShippingMethod());
        try {
            ShippingMethod.valueOf(shippingMethod);
        } catch (IllegalArgumentException exception) {
            throw new InvalidRequestException("Delivery shipping method is invalid.");
        }
        SupplierShippingDestinationEntity location = resolveLegacyDeliveryLocation(
                supplierShipping, supplierShippingRoute, request.getShippingLocationId());
        if (supplierShippingRoute == null && location == null) {
            throw new InvalidRequestException("Delivery shipping location is not an active destination of this purchase order.");
        }

        Map<Long, PurchaseOrderDeliveryDetailEntity> existingDetails = delivery.getDetails().stream()
                .filter(detail -> detail.getId() != null)
                .collect(Collectors.toMap(PurchaseOrderDeliveryDetailEntity::getId, detail -> detail));
        if (existingDetails.size() != request.getDetails().size()
                || !existingDetails.keySet().containsAll(request.getDetails().stream()
                .map(UpdatePurchaseOrderDeliveryRequest.Detail::getId).toList())) {
            throw new InvalidRequestException("Delivery details cannot be added or removed while editing.");
        }
        for (UpdatePurchaseOrderDeliveryRequest.Detail detailRequest : request.getDetails()) {
            if (detailRequest.getId() == null || detailRequest.getQuantity() == null
                    || detailRequest.getQuantity().signum() <= 0) {
                throw new InvalidRequestException("Delivery detail quantity must be greater than zero.");
            }
            validateNonNegative(detailRequest.getCartonCount(), "cartonCount");
            validateNonNegative(detailRequest.getPiecesPerCarton(), "piecesPerCarton");
            validateNonNegative(detailRequest.getNetWeightKg(), "netWeightKg");
            validateNonNegative(detailRequest.getGrossWeightKg(), "grossWeightKg");
            validateNonNegative(detailRequest.getLengthCm(), "lengthCm");
            validateNonNegative(detailRequest.getWidthCm(), "widthCm");
            validateNonNegative(detailRequest.getHeightCm(), "heightCm");
            validateNonNegative(detailRequest.getCbmM3(), "cbmM3");
            PurchaseOrderDeliveryDetailEntity detail = existingDetails.get(detailRequest.getId());
            detail.setQuantity(detailRequest.getQuantity());
            detail.setCartonCount(detailRequest.getCartonCount());
            detail.setPiecesPerCarton(detailRequest.getPiecesPerCarton());
            detail.setNetWeightKg(detailRequest.getNetWeightKg());
            detail.setGrossWeightKg(detailRequest.getGrossWeightKg());
            detail.setLengthCm(detailRequest.getLengthCm());
            detail.setWidthCm(detailRequest.getWidthCm());
            detail.setHeightCm(detailRequest.getHeightCm());
            detail.setCbmM3(detailRequest.getCbmM3());
            detail.setSortOrder(detailRequest.getSortOrder());
        }

        Map<Long, PurchaseOrderDeliveryScrapBoxEntity> existingBoxes = delivery.getScrapBoxes().stream()
                .filter(box -> box.getId() != null)
                .collect(Collectors.toMap(PurchaseOrderDeliveryScrapBoxEntity::getId, box -> box));
        List<UpdatePurchaseOrderDeliveryRequest.ScrapBox> requestedBoxes =
                Optional.ofNullable(request.getScrapBoxes()).orElse(List.of());
        if (existingBoxes.size() != requestedBoxes.size()
                || !existingBoxes.keySet().containsAll(requestedBoxes.stream()
                .map(UpdatePurchaseOrderDeliveryRequest.ScrapBox::getId).toList())) {
            throw new InvalidRequestException("Delivery boxes cannot be added or removed while editing.");
        }
        for (UpdatePurchaseOrderDeliveryRequest.ScrapBox boxRequest : requestedBoxes) {
            if (boxRequest.getId() == null) {
                throw new InvalidRequestException("Delivery box id is required.");
            }
            validateNonNegative(boxRequest.getNetWeightKg(), "scrapBox.netWeightKg");
            validateNonNegative(boxRequest.getGrossWeightKg(), "scrapBox.grossWeightKg");
            validateNonNegative(boxRequest.getLengthCm(), "scrapBox.lengthCm");
            validateNonNegative(boxRequest.getWidthCm(), "scrapBox.widthCm");
            validateNonNegative(boxRequest.getHeightCm(), "scrapBox.heightCm");
            validateNonNegative(boxRequest.getCbmM3(), "scrapBox.cbmM3");
            PurchaseOrderDeliveryScrapBoxEntity box = existingBoxes.get(boxRequest.getId());
            box.setNetWeightKg(boxRequest.getNetWeightKg());
            box.setGrossWeightKg(boxRequest.getGrossWeightKg());
            box.setLengthCm(boxRequest.getLengthCm());
            box.setWidthCm(boxRequest.getWidthCm());
            box.setHeightCm(boxRequest.getHeightCm());
            box.setCbmM3(boxRequest.getCbmM3());
            box.setSortOrder(boxRequest.getSortOrder());
        }

        delivery.setExpectedWarehouseDate(request.getExpectedWarehouseDate());
        delivery.setShippingMethod(shippingMethod);
        delivery.setShippingLocation(location);
        delivery.setSupplierShipping(supplierShipping);
        delivery.setSupplierShippingRoute(supplierShippingRoute);
        delivery.setShippingLocationNameSnapshot(deliveryLocationSnapshot(location, supplierShippingRoute));
        delivery.setUpdatedBy(userId);
        delivery.setUpdatedDate(now(DateUtil.getTimeZone()));
        purchaseOrderDeliveryRepository.save(delivery);
        purchaseOrderStatusService.refresh(purchaseOrder);
        return mapToDto(purchaseOrder);
    }

    private SupplierShippingRouteEntity resolveDeliveryRoute(
            SupplierShippingEntity shipping, Long routeId) throws InvalidRequestException {
        List<SupplierShippingRouteEntity> activeRoutes = shipping == null || shipping.getRoutes() == null
                ? List.of()
                : shipping.getRoutes().stream()
                .filter(route -> Boolean.TRUE.equals(route.getActive()))
                .sorted(Comparator.comparing(SupplierShippingRouteEntity::getId,
                        Comparator.nullsLast(Long::compareTo)))
                .toList();
        if (routeId == null) {
            if (activeRoutes.size() == 1) {
                return activeRoutes.getFirst();
            }
            if (!activeRoutes.isEmpty()) {
                throw new InvalidRequestException("กรุณาเลือกเส้นทางขนส่ง");
            }
            return null;
        }
        return activeRoutes.stream()
                .filter(route -> Objects.equals(route.getId(), routeId))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException(
                        "เส้นทางขนส่งไม่ได้อยู่ในผู้ให้บริการขนส่งของใบสั่งซื้อนี้"));
    }

    private String resolveDeliveryShippingMethod(
            PurchaseOrderEntity purchaseOrder,
            SupplierShippingRouteEntity route,
            String requestedMethod) {
        String method = requestedMethod;
        if (StringUtils.isBlank(method)) {
            method = purchaseOrder.getShippingMethodSnapshot();
        }
        if (StringUtils.isBlank(method) && route != null && route.getSupplierShipping() != null) {
            method = route.getSupplierShipping().getShippingMethod() == null
                    ? null : route.getSupplierShipping().getShippingMethod().name();
        }
        return StringUtils.upperCase(StringUtils.trimToEmpty(method), Locale.ROOT);
    }

    private SupplierShippingDestinationEntity resolveLegacyDeliveryLocation(
            SupplierShippingEntity shipping,
            SupplierShippingRouteEntity route,
            Long locationId) {
        if (route != null) {
            return null;
        }
        return Optional.ofNullable(shipping)
                .map(SupplierShippingEntity::getDestinations)
                .orElse(Set.of()).stream()
                .filter(destination -> Objects.equals(destination.getId(), locationId))
                .filter(destination -> Boolean.TRUE.equals(destination.getActive()))
                .findFirst().orElse(null);
    }

    private String deliveryLocationSnapshot(
            SupplierShippingDestinationEntity legacyLocation,
            SupplierShippingRouteEntity route) {
        if (legacyLocation != null) {
            return StringUtils.defaultIfBlank(legacyLocation.getDestinationName(), legacyLocation.getFullAddress());
        }
        if (route != null && route.getShippingRoute() != null
                && route.getShippingRoute().getDestinationLocation() != null) {
            return route.getShippingRoute().getDestinationLocation().getName();
        }
        return null;
    }

    private boolean saveProductionCompletionDelivery(
            PurchaseOrderEntity purchaseOrder,
            CompletePurchaseOrderProductionRequest.PurchaseOrderDelivery request,
            String note,
            String userId
    ) throws InvalidRequestException {
        if (request.getShippedDate() == null) {
            throw new InvalidRequestException("Delivery shippedDate is required.");
        }
        if (request.getExpectedWarehouseDate() == null) {
            throw new InvalidRequestException("Delivery expectedWarehouseDate is required.");
        }
        if (request.getExpectedWarehouseDate().isBefore(request.getShippedDate())) {
            throw new InvalidRequestException("Expected warehouse date cannot be before shipped date.");
        }
        if (request.getReceivedDate() != null && request.getReceivedDate().isBefore(request.getShippedDate())) {
            throw new InvalidRequestException("Received date cannot be before shipped date.");
        }
        Long selectedSupplierShippingId = request.getSupplierShippingId() != null
                ? request.getSupplierShippingId()
                : purchaseOrder.getSupplierShipping() == null ? null : purchaseOrder.getSupplierShipping().getId();
        if (selectedSupplierShippingId == null) {
            throw new InvalidRequestException("supplierShippingId is required");
        }
        SupplierShippingEntity supplierShipping = supplierShippingRepository
                .findByIdAndActiveTrue(selectedSupplierShippingId)
                .orElseThrow(() -> new InvalidRequestException("ไม่พบขนส่งที่ใช้งานอยู่"));
        SupplierShippingRouteEntity supplierShippingRoute = resolveDeliveryRoute(
                supplierShipping, request.getSupplierShippingRouteId());
        String shippingMethod = resolveDeliveryShippingMethod(
                purchaseOrder, supplierShippingRoute, request.getShippingMethod());
        try {
            ShippingMethod.valueOf(shippingMethod);
        } catch (IllegalArgumentException exception) {
            throw new InvalidRequestException("Delivery shipping method is invalid.");
        }
        SupplierShippingDestinationEntity location = resolveLegacyDeliveryLocation(
                supplierShipping, supplierShippingRoute, request.getShippingLocationId());
        if (supplierShippingRoute == null && location == null) {
            throw new InvalidRequestException("Delivery shipping location is not an active destination of this purchase order.");
        }
        if (request.getDetails() == null || request.getDetails().isEmpty()) {
            throw new InvalidRequestException("At least one purchase order delivery detail is required.");
        }

        List<PurchaseOrderDeliveryEntity> previousDeliveries = purchaseOrderDeliveryRepository
                .findAllByPurchaseOrder_PurchaseOrderNo(purchaseOrder.getPurchaseOrderNo());
        PurchaseOrderDeliveryEntity delivery;
        if (request.getDeliveryId() != null) {
            delivery = purchaseOrderDeliveryRepository.findAllByIdForUpdate(List.of(request.getDeliveryId()))
                    .stream()
                    .findFirst()
                    .orElseThrow(() -> new InvalidRequestException("ไม่พบเที่ยวส่งที่เลือก"));
            if (!Objects.equals(delivery.getPurchaseOrder().getPurchaseOrderNo(), purchaseOrder.getPurchaseOrderNo())) {
                throw new InvalidRequestException("เที่ยวส่งที่เลือกไม่ใช่ของใบสั่งซื้อนี้");
            }
            if (delivery.getStatus() != PurchaseOrderDeliveryStatus.DRAFT) {
                throw new InvalidRequestException("เลือกได้เฉพาะเที่ยวส่งที่มีสถานะฉบับร่างเท่านั้น");
            }
            delivery.getDetails().clear();
            delivery.getScrapBoxes().clear();
        } else {
            delivery = new PurchaseOrderDeliveryEntity();
            delivery.setPurchaseOrder(purchaseOrder);
            delivery.setDeliveryNo(String.format(Locale.ROOT, "%s-D%03d", purchaseOrder.getPurchaseOrderNo(),
                    purchaseOrderDeliveryRepository.countByPurchaseOrder_PurchaseOrderNo(purchaseOrder.getPurchaseOrderNo()) + 1));
            delivery.setCreatedBy(userId);
        }
        Map<String, BigDecimal> alreadyDelivered = new HashMap<>();
        Long selectedDeliveryId = request.getDeliveryId();
        previousDeliveries.stream()
                .filter(previous -> previous.getStatus() != PurchaseOrderDeliveryStatus.CANCELLED
                        && previous.getStatus() != PurchaseOrderDeliveryStatus.DRAFT)
                .filter(previous -> !Objects.equals(previous.getId(), selectedDeliveryId))
                .flatMap(previous -> previous.getDetails().stream())
                .forEach(detail -> alreadyDelivered.merge(
                        deliveryDetailKey(detail.getPurchaseOrderDetail().getId(),
                                detail.getPurchaseOrderDetailComponent() == null ? null : detail.getPurchaseOrderDetailComponent().getId()),
                        Optional.ofNullable(detail.getQuantity()).orElse(BigDecimal.ZERO),
                        BigDecimal::add
                ));

        delivery.setShippedAt(request.getShippedDate().atStartOfDay(DateUtil.getTimeZone()));
        delivery.setExpectedWarehouseDate(request.getExpectedWarehouseDate());
        delivery.setReceivedAt(request.getReceivedDate() == null ? null
                : request.getReceivedDate().atStartOfDay(DateUtil.getTimeZone()));
        delivery.setShippingMethod(shippingMethod);
        delivery.setContainerStatus(delivery.requiresContainer()
                ? DeliveryContainerStatus.NOT_ASSIGNED
                : null);
        delivery.setShippingLocation(location);
        delivery.setSupplierShipping(supplierShipping);
        delivery.setSupplierShippingRoute(supplierShippingRoute);
        delivery.setShippingLocationNameSnapshot(deliveryLocationSnapshot(location, supplierShippingRoute));
        delivery.setStatus(request.getReceivedDate() == null
                ? PurchaseOrderDeliveryStatus.HANDED_OVER_TO_CARRIER
                : PurchaseOrderDeliveryStatus.RECEIVED_AT_WAREHOUSE);
        delivery.setRemark(StringUtils.trimToNull(note));
        delivery.setUpdatedBy(userId);

        List<PurchaseOrderDeliveryScrapBoxEntity> scrapBoxes = buildDeliveryScrapBoxes(request, delivery);
        Set<Integer> usedScrapBoxes = new HashSet<>();
        Set<String> scrapBoxComponents = new HashSet<>();
        Map<String, BigDecimal> requestTotals = new HashMap<>();
        for (CompletePurchaseOrderProductionRequest.Detail detailRequest : request.getDetails()) {
            if (detailRequest == null) {
                throw new InvalidRequestException("Delivery detail is required.");
            }
            Integer scrapBoxIndex = detailRequest.getScrapBoxIndex();
            if (scrapBoxIndex != null) {
                if (scrapBoxIndex < 0 || scrapBoxIndex >= scrapBoxes.size()
                        || detailRequest.getPurchaseOrderDetailComponentId() == null) {
                    throw new InvalidRequestException("Scrap box detail must reference a valid box and component.");
                }
                usedScrapBoxes.add(scrapBoxIndex);
            }
            if (detailRequest.getPurchaseOrderDetailId() == null || detailRequest.getQuantity() == null
                    || detailRequest.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new InvalidRequestException("Delivery detail requires a purchase order item and quantity greater than zero.");
            }
            PurchaseOrderDetailEntity orderItem = purchaseOrder.getItems().stream()
                    .filter(item -> Objects.equals(item.getId(), detailRequest.getPurchaseOrderDetailId()))
                    .findFirst()
                    .orElseThrow(() -> new InvalidRequestException("Delivery detail item does not belong to this purchase order."));
            if (orderItem.getLineType() != null
                    && !com.nutalig.constant.OrderLineType.PRODUCT.equals(orderItem.getLineType())) {
                throw new InvalidRequestException("Only product lines can be included in delivery details.");
            }
            PurchaseOrderDetailComponentEntity component = null;
            BigDecimal orderedQuantity = orderItem.getQuantity();
            if (detailRequest.getPurchaseOrderDetailComponentId() != null) {
                component = orderItem.getComponents().stream()
                        .filter(value -> Objects.equals(value.getId(), detailRequest.getPurchaseOrderDetailComponentId()))
                        .findFirst()
                        .orElseThrow(() -> new InvalidRequestException("Delivery component does not belong to the selected purchase order item."));
                orderedQuantity = Optional.ofNullable(orderItem.getQuantity()).orElse(BigDecimal.ZERO)
                        .multiply(Optional.ofNullable(component.getQuantityPerItem()).orElse(BigDecimal.ZERO));
            }
            String key = deliveryDetailKey(orderItem.getId(), component == null ? null : component.getId());
            if (scrapBoxIndex != null && !scrapBoxComponents.add(scrapBoxIndex + ":" + key)) {
                throw new InvalidRequestException("A component can only appear once in each scrap box.");
            }
            BigDecimal requestedTotal = requestTotals.merge(key, detailRequest.getQuantity(), BigDecimal::add);
            BigDecimal priorQuantity = alreadyDelivered.getOrDefault(key, BigDecimal.ZERO);
//            if (orderedQuantity != null && priorQuantity.add(requestedTotal).compareTo(orderedQuantity) > 0) {
//                throw new InvalidRequestException("Delivery quantity exceeds the remaining purchase order quantity for "
//                        + (component == null ? orderItem.getName() : component.getComponentName()) + ".");
//            }
            validateNonNegative(detailRequest.getCartonCount(), "cartonCount");
            validateNonNegative(detailRequest.getPiecesPerCarton(), "piecesPerCarton");
            validateNonNegative(detailRequest.getNetWeightKg(), "netWeightKg");
            validateNonNegative(detailRequest.getGrossWeightKg(), "grossWeightKg");
            validateNonNegative(detailRequest.getLengthCm(), "lengthCm");
            validateNonNegative(detailRequest.getWidthCm(), "widthCm");
            validateNonNegative(detailRequest.getHeightCm(), "heightCm");
            validateNonNegative(detailRequest.getCbmM3(), "cbmM3");

            PurchaseOrderDeliveryDetailEntity detail = new PurchaseOrderDeliveryDetailEntity();
            detail.setPurchaseOrderDetail(orderItem);
            detail.setPurchaseOrderDetailComponent(component);
            detail.setProductNameSnapshot(orderItem.getName());
            detail.setComponentNameSnapshot(component == null ? null : component.getComponentName());
            detail.setQuantity(detailRequest.getQuantity());
            if (scrapBoxIndex == null) {
                detail.setCartonCount(detailRequest.getCartonCount());
                detail.setPiecesPerCarton(detailRequest.getPiecesPerCarton());
                detail.setNetWeightKg(detailRequest.getNetWeightKg());
                detail.setGrossWeightKg(detailRequest.getGrossWeightKg());
                detail.setLengthCm(detailRequest.getLengthCm());
                detail.setWidthCm(detailRequest.getWidthCm());
                detail.setHeightCm(detailRequest.getHeightCm());
                detail.setCbmM3(detailRequest.getCbmM3());
            } else {
                detail.setScrapBox(scrapBoxes.get(scrapBoxIndex));
            }
            detail.setSortOrder(detailRequest.getSortOrder());
            delivery.addDetail(detail);
        }
        if (usedScrapBoxes.size() != scrapBoxes.size()) {
            throw new InvalidRequestException("Each scrap box must contain at least one component.");
        }
        purchaseOrderDeliveryRepository.save(delivery);
        boolean allQuantitiesDelivered = hasNoRemainingDeliveryQuantity(purchaseOrder, alreadyDelivered, requestTotals);
        recordProductionDeliveryActivity(purchaseOrder, delivery, allQuantitiesDelivered, userId);
        return allQuantitiesDelivered;
    }

    private void recordProductionDeliveryActivity(
            PurchaseOrderEntity purchaseOrder,
            PurchaseOrderDeliveryEntity delivery,
            boolean allQuantitiesDelivered,
            String userId
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("purchaseOrderNo", purchaseOrder.getPurchaseOrderNo());
        snapshot.put("deliveryId", delivery.getId());
        snapshot.put("deliveryNo", delivery.getDeliveryNo());
        snapshot.put("shippedDate", delivery.getShippedAt().toLocalDate().toString());
        snapshot.put("expectedWarehouseDate", delivery.getExpectedWarehouseDate().toString());
        snapshot.put("shippingMethod", delivery.getShippingMethod());
        snapshot.put("shippingLocationId", delivery.getShippingLocation() == null
                ? null : delivery.getShippingLocation().getId());
        snapshot.put("shippingLocationName", delivery.getShippingLocationNameSnapshot());
        snapshot.put("supplierShippingId", delivery.getSupplierShipping() == null
                ? null : delivery.getSupplierShipping().getId());
        snapshot.put("supplierShippingRouteId", delivery.getSupplierShippingRoute() == null
                ? null : delivery.getSupplierShippingRoute().getId());
        snapshot.put("shippingRouteCode", delivery.getSupplierShippingRoute() == null
                || delivery.getSupplierShippingRoute().getShippingRoute() == null
                ? null : delivery.getSupplierShippingRoute().getShippingRoute().getRouteCode());
        snapshot.put("originLocationName", delivery.getSupplierShippingRoute() == null
                || delivery.getSupplierShippingRoute().getShippingRoute() == null
                || delivery.getSupplierShippingRoute().getShippingRoute().getOriginLocation() == null
                ? null : delivery.getSupplierShippingRoute().getShippingRoute().getOriginLocation().getName());
        snapshot.put("destinationLocationName", delivery.getSupplierShippingRoute() == null
                || delivery.getSupplierShippingRoute().getShippingRoute() == null
                || delivery.getSupplierShippingRoute().getShippingRoute().getDestinationLocation() == null
                ? null : delivery.getSupplierShippingRoute().getShippingRoute().getDestinationLocation().getName());
        snapshot.put("note", delivery.getRemark());
        snapshot.put("allQuantitiesDelivered", allQuantitiesDelivered);
        snapshot.put("details", delivery.getDetails().stream().map(item -> {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("purchaseOrderDetailId", item.getPurchaseOrderDetail().getId());
            values.put("purchaseOrderDetailComponentId", item.getPurchaseOrderDetailComponent() == null
                    ? null : item.getPurchaseOrderDetailComponent().getId());
            values.put("productName", item.getProductNameSnapshot());
            values.put("componentName", item.getComponentNameSnapshot());
            values.put("quantity", item.getQuantity());
            values.put("scrapBoxId", item.getScrapBox() == null ? null : item.getScrapBox().getId());
            values.put("cartonCount", item.getCartonCount());
            values.put("piecesPerCarton", item.getPiecesPerCarton());
            values.put("netWeightKg", item.getNetWeightKg());
            values.put("grossWeightKg", item.getGrossWeightKg());
            values.put("lengthCm", item.getLengthCm());
            values.put("widthCm", item.getWidthCm());
            values.put("heightCm", item.getHeightCm());
            values.put("cbmM3", item.getCbmM3());
            return values;
        }).toList());
        snapshot.put("scrapBoxes", delivery.getScrapBoxes().stream().map(box -> {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("id", box.getId());
            values.put("netWeightKg", box.getNetWeightKg());
            values.put("grossWeightKg", box.getGrossWeightKg());
            values.put("lengthCm", box.getLengthCm());
            values.put("widthCm", box.getWidthCm());
            values.put("heightCm", box.getHeightCm());
            values.put("cbmM3", box.getCbmM3());
            return values;
        }).toList());
        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                purchaseOrder.getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.API,
                "บันทึกเที่ยวส่ง " + delivery.getDeliveryNo() + " สำหรับใบสั่งซื้อเลขที่ "
                        + purchaseOrder.getPurchaseOrderNo()
                        + (allQuantitiesDelivered ? " (ส่งครบแล้ว)" : " (ยังส่งไม่ครบ)"),
                snapshot
        );
    }

    private List<PurchaseOrderDeliveryScrapBoxEntity> buildDeliveryScrapBoxes(
            CompletePurchaseOrderProductionRequest.PurchaseOrderDelivery request,
            PurchaseOrderDeliveryEntity delivery
    ) throws InvalidRequestException {
        List<PurchaseOrderDeliveryScrapBoxEntity> boxes = new ArrayList<>();
        for (CompletePurchaseOrderProductionRequest.ScrapBox source :
                Optional.ofNullable(request.getScrapBoxes()).orElse(List.of())) {
            if (source == null) throw new InvalidRequestException("Scrap box is required.");
            validateNonNegative(source.getNetWeightKg(), "scrapBox.netWeightKg");
            validateNonNegative(source.getGrossWeightKg(), "scrapBox.grossWeightKg");
            validateNonNegative(source.getLengthCm(), "scrapBox.lengthCm");
            validateNonNegative(source.getWidthCm(), "scrapBox.widthCm");
            validateNonNegative(source.getHeightCm(), "scrapBox.heightCm");
            validateNonNegative(source.getCbmM3(), "scrapBox.cbmM3");
            PurchaseOrderDeliveryScrapBoxEntity box = new PurchaseOrderDeliveryScrapBoxEntity();
            box.setSortOrder(boxes.size());
            box.setNetWeightKg(source.getNetWeightKg());
            box.setGrossWeightKg(source.getGrossWeightKg());
            box.setLengthCm(source.getLengthCm());
            box.setWidthCm(source.getWidthCm());
            box.setHeightCm(source.getHeightCm());
            BigDecimal cbm = source.getCbmM3();
            if (cbm == null && source.getLengthCm() != null && source.getWidthCm() != null && source.getHeightCm() != null) {
                cbm = source.getLengthCm().multiply(source.getWidthCm()).multiply(source.getHeightCm())
                        .divide(new BigDecimal("1000000"), 6, RoundingMode.HALF_UP);
            }
            box.setCbmM3(cbm);
            delivery.addScrapBox(box);
            boxes.add(box);
        }
        return boxes;
    }

    private boolean hasNoRemainingDeliveryQuantity(
            PurchaseOrderEntity purchaseOrder,
            Map<String, BigDecimal> alreadyDelivered,
            Map<String, BigDecimal> requestTotals
    ) {
        for (PurchaseOrderDetailEntity item : purchaseOrder.getItems()) {
            if (item.getLineType() != null
                    && !com.nutalig.constant.OrderLineType.PRODUCT.equals(item.getLineType())) {
                continue;
            }
            if (item.getComponents() == null || item.getComponents().isEmpty()) {
                if (hasRemainingDeliveryQuantity(item.getId(), null, item.getQuantity(), alreadyDelivered, requestTotals)) {
                    return false;
                }
                continue;
            }
            for (PurchaseOrderDetailComponentEntity component : item.getComponents()) {
                BigDecimal orderedQuantity = Optional.ofNullable(item.getQuantity()).orElse(BigDecimal.ZERO)
                        .multiply(Optional.ofNullable(component.getQuantityPerItem()).orElse(BigDecimal.ZERO));
                if (hasRemainingDeliveryQuantity(item.getId(), component.getId(), orderedQuantity,
                        alreadyDelivered, requestTotals)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean hasRemainingDeliveryQuantity(
            Long purchaseOrderDetailId,
            Long componentId,
            BigDecimal orderedQuantity,
            Map<String, BigDecimal> alreadyDelivered,
            Map<String, BigDecimal> requestTotals
    ) {
        if (orderedQuantity == null || orderedQuantity.signum() <= 0) return false;
        String key = deliveryDetailKey(purchaseOrderDetailId, componentId);
        BigDecimal deliveredQuantity = alreadyDelivered.getOrDefault(key, BigDecimal.ZERO)
                .add(requestTotals.getOrDefault(key, BigDecimal.ZERO));
        return deliveredQuantity.compareTo(orderedQuantity) < 0;
    }

    private String deliveryDetailKey(Long purchaseOrderDetailId, Long componentId) {
        return purchaseOrderDetailId + ":" + (componentId == null ? "PRODUCT" : componentId);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto updateMilestone(
            String purchaseOrderNo,
            PurchaseOrderMilestoneCode milestoneCode,
            LocalDate plannedDate,
            String note,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(entity, userId);
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now(DateUtil.getTimeZone()));
        purchaseOrderMilestoneService.completeMilestone(
                entity, milestoneCode, plannedDate, note, userId
        );
        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto updateProductionExpectedEndDate(
            String purchaseOrderNo,
            LocalDate expectedEndDate,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(entity, userId);
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now(DateUtil.getTimeZone()));
        purchaseOrderMilestoneService.updateProductionExpectedEndDate(entity, expectedEndDate, userId);
        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderTimelineDto skipProofMilestone(
            String purchaseOrderNo,
            PurchaseOrderMilestoneCode milestoneCode,
            String reason,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderEntity entity = purchaseOrderRepository.findByIdForUpdate(purchaseOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Purchase order " + purchaseOrderNo + " not found."));
        validateProductionVisibility(entity, userId);
        purchaseOrderMilestoneService.skipProof(entity, milestoneCode, reason, userId);
        return toProductionTimelineDto(entity);
    }

    private void validateProductionVisibility(PurchaseOrderEntity entity, String userId)
            throws DataNotFoundException, InvalidRequestException {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        String role = user.getUserRoleEntity() != null ? user.getUserRoleEntity().getRoleCode() : null;
        if (Set.of("SUPER_ADMIN", "ADMIN", "SALES_MANAGER", "PROCUREMENT", "PROCUREMENT_MANAGER", "PROCUREMENT_ADMIN", "PROCUREMENT_MANAGE").contains(role)) return;
        String employeeId = user.getEmployeeEntity() != null ? user.getEmployeeEntity().getEmployeeId() : null;
        String salesId = entity.getSalesOrder() != null && entity.getSalesOrder().getSales() != null
                ? entity.getSalesOrder().getSales().getEmployeeId() : null;
        if (!StringUtils.equals(role, "SALES") || !StringUtils.equals(employeeId, salesId)) {
            throw new InvalidRequestException("You do not have access to this purchase order timeline.");
        }
    }

    private PurchaseOrderProductionCalendarDto toProductionCalendarDto(PurchaseOrderEntity entity) {
        PurchaseOrderProductionCalendarDto dto = new PurchaseOrderProductionCalendarDto();
        dto.setPurchaseOrderNo(entity.getPurchaseOrderNo());
        dto.setSalesOrderNo(entity.getSalesOrder() != null ? entity.getSalesOrder().getSalesOrderNo() : null);
        dto.setSalesName(entity.getSalesOrder() != null && entity.getSalesOrder().getSales() != null
                ? com.nutalig.utils.EmployeeDisplayNameUtil.format(entity.getSalesOrder().getSales()) : null);
        dto.setSupplierName(StringUtils.defaultIfBlank(entity.getSupplierNameSnapshot(),
                entity.getSupplier() != null ? entity.getSupplier().getSupplierName() : null));
        dto.setCustomer(entity.getSalesOrder() != null
                ? customerMapper.toDto(entity.getSalesOrder().getCustomer()) : null);
        dto.setStartDate(entity.getProductionStartedDate());
        dto.setExpectedFinishDate(entity.getProductionExpectedEndDate());
        dto.setActualFinishDate(entity.getProductionCompletedDate());
        dto.setStatus(entity.getStatus() != null ? entity.getStatus().name() : null);
        dto.setOverdue(isProductionOverdue(entity));
        return dto;
    }

    private boolean isProductionOverdue(PurchaseOrderEntity entity) {
        return entity.getProductionExpectedEndDate() != null
                && entity.getProductionCompletedDate() == null
                && LocalDate.now(DateUtil.getTimeZone()).isAfter(entity.getProductionExpectedEndDate());
    }

    private Specification<PurchaseOrderEntity> buildSearchCriteria(SearchPurchaseOrderRequest request) {
        return Specification.<PurchaseOrderEntity>where(null)
                .and(purchaseOrderNoEqual(request.getPurchaseOrderNo()))
                .and(salesOrderNoEqual(request.getSalesOrderNo()))
                .and(salesIdEqual(request.getSalesId()))
                .and(supplierIdEqual(request.getSupplierId()))
                .and(statusFilter(request.getStatus(), request.getStatuses()))
                .and(shippingMethodContains(request.getShippingMethod()))
                .and(docDateBetween(request.getDocDateStart(), request.getDocDateEnd()))
                .and(keywordContains(request.getKeyword()));
    }

    private Specification<PurchaseOrderEntity> statusFilter(
            PurchaseOrderStatus status,
            List<PurchaseOrderStatus> statuses
    ) {
        if (statuses != null && !statuses.isEmpty()) {
            return statusIn(statuses);
        }
        return statusEqual(status);
    }

    private void validateCreateRequest(CreatePurchaseOrderRequest request, List<MultipartFile> attachments) throws InvalidRequestException {
        if (request == null) {
            throw new InvalidRequestException("request is required");
        }
        if (StringUtils.isBlank(request.getSalesOrderNo())) {
            throw new InvalidRequestException("salesOrderNo is required");
        }
        if (StringUtils.isBlank(request.getSupplierId())) {
            throw new InvalidRequestException("supplierId is required");
        }
        if (request.getSupplierShippingId() == null) {
            throw new InvalidRequestException("supplierShippingId is required");
        }
    }

    private Map<Long, CreatePurchaseOrderRequest.Item> getRequestedCreateItems(
            List<SalesOrderDetailEntity> sourceItems,
            List<CreatePurchaseOrderRequest.Item> requestedItems
    ) throws InvalidRequestException {
        if (requestedItems == null || requestedItems.isEmpty()) {
            return Map.of();
        }

        Set<Long> sourceItemIds = sourceItems.stream()
                .map(SalesOrderDetailEntity::getId)
                .collect(java.util.stream.Collectors.toSet());
        Map<Long, CreatePurchaseOrderRequest.Item> requestedById = new HashMap<>();
        for (CreatePurchaseOrderRequest.Item item : requestedItems) {
            if (item == null) {
                throw new InvalidRequestException("Invalid purchase order item.");
            }
            if (item.getSalesOrderDetailId() == null) {
                continue;
            }
            if (!sourceItemIds.contains(item.getSalesOrderDetailId())) {
                throw new InvalidRequestException("Invalid purchase order item.");
            }
            if (requestedById.put(item.getSalesOrderDetailId(), item) != null) {
                throw new InvalidRequestException("Duplicate purchase order item.");
            }
            validateNonNegative(item.getQuantity(), "item.quantity");
            validateNonNegative(item.getSupplierUnitPrice(), "item.supplierUnitPrice");
            validateNonNegative(item.getSupplierShippingCost(), "item.supplierShippingCost");
        }
        return requestedById;
    }

    private List<CreatePurchaseOrderRequest.Item> getManualCreateItems(
            List<CreatePurchaseOrderRequest.Item> requestedItems
    ) throws InvalidRequestException {
        if (requestedItems == null || requestedItems.isEmpty()) {
            return List.of();
        }
        List<CreatePurchaseOrderRequest.Item> manualItems = new ArrayList<>();
        for (CreatePurchaseOrderRequest.Item item : requestedItems) {
            if (item == null || item.getSalesOrderDetailId() != null) {
                continue;
            }
            if (StringUtils.isBlank(item.getName())) {
                throw new InvalidRequestException("item.name is required for a new purchase order item.");
            }
            validateNonNegative(item.getQuantity(), "item.quantity");
            validateNonNegative(item.getSupplierUnitPrice(), "item.supplierUnitPrice");
            validateNonNegative(item.getSupplierShippingCost(), "item.supplierShippingCost");
            manualItems.add(item);
        }
        return manualItems;
    }

    private void validateNonNegative(BigDecimal value, String fieldName) throws InvalidRequestException {
        if (value != null && value.compareTo(BigDecimal.ZERO) < 0) {
            throw new InvalidRequestException(fieldName + " must not be negative.");
        }
    }

    private void applySupplierQuoteTierCost(
            PurchaseOrderDetailEntity detail,
            Long supplierQuoteTierId,
            Currency requestedCurrency,
            BigDecimal requestedUnitPrice,
            BigDecimal requestedShippingCost,
            BigDecimal requestedTotalUnitCost,
            BigDecimal requestedUnitPriceOverride
    ) throws DataNotFoundException {
        if (supplierQuoteTierId == null) {
            detail.setSupplierCurrency(requestedCurrency);
            detail.setSupplierUnitPrice(requestedUnitPrice);
            detail.setSupplierShippingCost(requestedShippingCost);
            detail.setSupplierTotalUnitCost(calculateSupplierTotalUnitCost(
                    detail, requestedUnitPrice, requestedShippingCost, requestedTotalUnitCost));
            return;
        }

        RfqSupplierQuoteTierEntity tier = rfqSupplierQuoteTierRepository.findById(supplierQuoteTierId)
                .orElseThrow(() -> new DataNotFoundException("Supplier quote tier " + supplierQuoteTierId + " not found."));
        BigDecimal shippingCost = defaultIfNull(tier.getShippingCost());
        BigDecimal unitPrice = tier.getProductPrice();
        if (requestedUnitPriceOverride != null
                && requestedUnitPriceOverride.compareTo(tier.getProductPrice()) != 0) {
            unitPrice = requestedUnitPriceOverride;
        }
        detail.setSupplierCurrency(tier.getCurrency());
        detail.setSupplierUnitPrice(unitPrice);
        detail.setSupplierShippingCost(shippingCost);
        detail.setSupplierTotalUnitCost(calculateSupplierTotalUnitCost(
                detail, unitPrice, shippingCost, null));
    }

    private BigDecimal calculateSupplierTotalUnitCost(
            PurchaseOrderDetailEntity detail,
            BigDecimal supplierUnitPrice,
            BigDecimal supplierShippingCost,
            BigDecimal requestedTotalUnitCost
    ) {
        if (detail.getLineType() == OrderLineType.PRODUCT) {
            return defaultIfNull(supplierUnitPrice);
        }
        return requestedTotalUnitCost != null
                ? requestedTotalUnitCost
                : defaultIfNull(supplierUnitPrice).add(defaultIfNull(supplierShippingCost));
    }

    private OrderLineType resolvePurchaseOrderLineType(
            OrderLineType requestedLineType,
            OrderLineType previousLineType,
            String itemName
    ) {
        if (StringUtils.equalsIgnoreCase(StringUtils.trimToEmpty(itemName), "delivery")) {
            return OrderLineType.ADDITIONAL_COST;
        }
        if (requestedLineType != null) {
            return requestedLineType;
        }
        return previousLineType == null ? OrderLineType.PRODUCT : previousLineType;
    }

    private String generatePurchaseOrderNo() {
        for (int attempt = 0; attempt < 10_000; attempt++) {
            String purchaseOrderNo = generatedIdSequenceService.getNextIdWithMonth(PURCHASE_ORDER_PREFIX, 4);
            if (!purchaseOrderRepository.existsById(purchaseOrderNo)) {
                return purchaseOrderNo;
            }
            log.warn("Skip existing purchase order number {} while synchronizing generated sequence", purchaseOrderNo);
        }
        throw new IllegalStateException("Cannot generate an unused purchase order number");
    }

    private void replacePurchaseOrderItems(PurchaseOrderEntity entity, List<UpdatePurchaseOrderDetailRequest> itemRequests)
            throws DataNotFoundException, InvalidRequestException {
        Map<Long, PurchaseOrderDetailEntity> existingById = new HashMap<>();
        for (PurchaseOrderDetailEntity item : entity.getItems()) {
            if (item.getId() != null) {
                existingById.put(item.getId(), item);
            }
        }

        List<PurchaseOrderDetailEntity> existingItems = new ArrayList<>(entity.getItems());
        for (PurchaseOrderDetailEntity existingItem : existingItems) {
            boolean requested = existingItem.getId() != null
                    && itemRequests.stream().anyMatch(item -> Objects.equals(item.getId(), existingItem.getId()));
            if (requested) continue;
            if (existingItem.getId() != null
                    && purchaseOrderDeliveryRepository.existsByPurchaseOrderDetailId(existingItem.getId())) {
                throw new InvalidRequestException("Purchase order detail " + existingItem.getId()
                        + " is already used by a delivery and cannot be removed.");
            }
            entity.removeItem(existingItem);
        }

        int lineNo = 1;
        for (UpdatePurchaseOrderDetailRequest itemRequest : itemRequests) {
            PurchaseOrderDetailEntity previousItem = itemRequest.getId() != null
                    ? existingById.get(itemRequest.getId())
                    : null;

            PurchaseOrderDetailEntity detail = previousItem != null
                    ? previousItem : new PurchaseOrderDetailEntity();
            Long previousSupplierQuoteTierId = previousItem == null ? null : previousItem.getSupplierQuoteTierId();
            detail.setSalesOrderDetail(previousItem != null ? previousItem.getSalesOrderDetail() : null);
            detail.setLineNo(lineNo++);
            detail.setName(StringUtils.trimToNull(itemRequest.getName()));
            detail.setType(StringUtils.trimToNull(itemRequest.getType()));
            detail.setCapacity(StringUtils.trimToNull(itemRequest.getCapacity()));
            detail.setSize(StringUtils.trimToNull(itemRequest.getSize()));
            detail.setSpec(StringUtils.trimToNull(itemRequest.getSpec()));
            detail.setQuantity(defaultIfNull(itemRequest.getQuantity()));
            detail.setImageUrl(StringUtils.trimToNull(itemRequest.getImageUrl()));
            detail.setRfqDetailId(itemRequest.getRfqDetailId());
            detail.setRfqTierId(itemRequest.getRfqTierId());
            detail.setRfqTierSplitId(itemRequest.getRfqTierSplitId() != null ? itemRequest.getRfqTierSplitId()
                    : previousItem != null ? previousItem.getRfqTierSplitId() : null);
            detail.setQuotationDetailId(itemRequest.getQuotationDetailId());
            detail.setShippingMethod(StringUtils.trimToNull(itemRequest.getShippingMethod()));
            detail.setSupplierQuoteTierId(itemRequest.getSupplierQuoteTierId());
            detail.setLineType(resolvePurchaseOrderLineType(
                    itemRequest.getLineType(),
                    previousItem == null ? null : previousItem.getLineType(),
                    detail.getName()
            ));
            applySupplierQuoteTierCost(detail, detail.getSupplierQuoteTierId(),
                    itemRequest.getSupplierCurrency(), itemRequest.getSupplierUnitPrice(),
                    itemRequest.getSupplierShippingCost(), null, itemRequest.getSupplierUnitPrice());
            if (itemRequest.getComponents() != null) {
                detail.getComponents().clear();
                replaceComponents(detail, itemRequest.getComponents());
            } else if (previousItem != null) {
                // Keep the existing component snapshots when the client does not send components.
            } else {
                snapshotComponentsFromSupplierQuote(detail);
            }
            if (previousItem != null && Objects.equals(previousSupplierQuoteTierId, detail.getSupplierQuoteTierId())) {
                purchaseOrderCbmService.recalculateDetail(detail);
            } else {
                purchaseOrderCbmService.snapshotFromSupplierQuote(detail);
            }
            if (previousItem == null) {
                entity.addItem(detail);
            }
        }
    }

    private void replaceComponents(PurchaseOrderDetailEntity detail, List<PurchaseOrderDetailComponentRequest> requests) throws InvalidRequestException {
        if (requests == null) return;
        int index = 0;
        for (PurchaseOrderDetailComponentRequest request : requests) {
            if (request == null) continue;
            String name = StringUtils.trimToNull(request.getComponentName());
            BigDecimal quantity = request.getQuantityPerItem();
            if (name == null) throw new InvalidRequestException("componentName is required");
            if (quantity == null || quantity.signum() <= 0) throw new InvalidRequestException("quantityPerItem must be greater than zero");
            PurchaseOrderDetailComponentEntity component = new PurchaseOrderDetailComponentEntity();
            component.setSourceQuoteDetailPackageId(request.getSourceQuoteDetailPackageId());
            component.setComponentCode(StringUtils.trimToNull(request.getComponentCode()));
            component.setComponentName(name);
            component.setSpecification(StringUtils.trimToNull(request.getSpecification()));
            component.setQuantityPerItem(quantity);
            component.setUnit(StringUtils.defaultIfBlank(StringUtils.trimToNull(request.getUnit()), "pcs"));
            component.setRemark(StringUtils.trimToNull(request.getRemark()));
            component.setSortOrder(request.getSortOrder() == null ? index : request.getSortOrder());
            detail.addComponent(component);
            index++;
        }
    }

    private void copyComponents(PurchaseOrderDetailEntity source, PurchaseOrderDetailEntity target) {
        for (PurchaseOrderDetailComponentEntity old : source.getComponents()) {
            PurchaseOrderDetailComponentEntity component = new PurchaseOrderDetailComponentEntity();
            component.setSourceQuoteDetailPackageId(old.getSourceQuoteDetailPackageId());
            component.setComponentCode(old.getComponentCode());
            component.setComponentName(old.getComponentName());
            component.setSpecification(old.getSpecification());
            component.setQuantityPerItem(old.getQuantityPerItem());
            component.setUnit(old.getUnit());
            component.setRemark(old.getRemark());
            component.setSortOrder(old.getSortOrder());
            target.addComponent(component);
        }
    }

    private void snapshotComponentsFromSupplierQuote(PurchaseOrderDetailEntity detail) {
        if (detail.getSupplierQuoteTierId() == null) {
            log.warn("Cannot snapshot PO components: supplierQuoteTierId is null");
            return;
        }
        rfqSupplierQuoteTierRepository.findById(detail.getSupplierQuoteTierId())
                .map(RfqSupplierQuoteTierEntity::getQuoteDetail)
                .ifPresent(quoteDetail -> {
                    if (quoteDetail.getPackages() != null && !quoteDetail.getPackages().isEmpty()) {
                        snapshotComponentsFromDetailPackages(detail, quoteDetail.getPackages());
                        return;
                    }
                    List<RfqSupplierQuotePackageEntity> quotePackages = quoteDetail.getSupplierQuote().getPackages();
                    if (quotePackages == null || quotePackages.isEmpty()) {
                        log.warn("Cannot snapshot PO components: no packages for supplierQuoteTierId {}",
                                detail.getSupplierQuoteTierId());
                        return;
                    }
                    int index = 0;
                    for (RfqSupplierQuotePackageEntity source : quotePackages) {
                        addComponentSnapshot(detail, source.getId(), source.getPackageName(),
                                source.getPackageDimension(), source.getPackageWeight(),
                                source.getPackageCapacity(), source.getSortOrder(), index++);
                    }
                });
    }

    private void snapshotComponentsFromDetailPackages(
            PurchaseOrderDetailEntity detail,
            List<RfqSupplierQuoteDetailPackageEntity> sources
    ) {
        int index = 0;
        for (RfqSupplierQuoteDetailPackageEntity source : sources) {
            addComponentSnapshot(detail, source.getId(), source.getPackageName(),
                    source.getPackageDimension(), source.getPackageWeight(),
                    source.getPackageCapacity(), source.getSortOrder(), index++);
        }
    }

    private void addComponentSnapshot(
            PurchaseOrderDetailEntity detail,
            Long sourceId,
            String name,
            String dimension,
            String weight,
            String capacity,
            Integer sortOrder,
            int fallbackSortOrder
    ) {
        PurchaseOrderDetailComponentEntity component = new PurchaseOrderDetailComponentEntity();
        component.setSourceQuoteDetailPackageId(sourceId);
        component.setComponentName(StringUtils.defaultIfBlank(StringUtils.trimToNull(name), "ไม่ระบุชื่อชิ้นส่วน"));
        component.setSpecification(null);
        component.setQuantityPerItem(BigDecimal.ONE);
        component.setUnit("pcs");
        component.setSortOrder(sortOrder == null ? fallbackSortOrder : sortOrder);
        detail.addComponent(component);
    }

    private String joinSourcePackageSpecification(String dimension, String weight, String capacity) {
        List<String> values = new ArrayList<>();
        if (StringUtils.isNotBlank(dimension)) values.add("ขนาด: " + dimension);
        if (StringUtils.isNotBlank(weight)) values.add("น้ำหนัก: " + weight);
        if (StringUtils.isNotBlank(capacity)) values.add("ความจุ: " + capacity);
        return values.isEmpty() ? null : String.join("; ", values);
    }

    private void attachFiles(
            PurchaseOrderEntity entity,
            List<MultipartFile> attachments,
            PurchaseOrderAttachmentDocumentType documentType,
            UserEntity user,
            ZonedDateTime now
    ) throws Exception {
        if (attachments == null || attachments.isEmpty()) {
            return;
        }
        int nextSortOrder = entity.getAttachments().stream()
                .filter(item -> Boolean.TRUE.equals(item.getActive()))
                .map(PurchaseOrderAttachmentEntity::getSortOrder)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;

        for (MultipartFile attachment : attachments) {
            if (attachment == null || attachment.isEmpty()) {
                continue;
            }

            UploadFileResponse upload = fileStorageService.uploadFile(attachment);
            PurchaseOrderAttachmentEntity attachmentEntity = new PurchaseOrderAttachmentEntity();
            attachmentEntity.setDocumentType(Optional.ofNullable(documentType)
                    .orElse(PurchaseOrderAttachmentDocumentType.OTHER));
            attachmentEntity.setFileName(upload.getFileName());
            attachmentEntity.setOriginalFileName(StringUtils.trimToNull(attachment.getOriginalFilename()));
            attachmentEntity.setFileUrl(upload.getUrl());
            attachmentEntity.setContentType(StringUtils.trimToNull(upload.getContentType()));
            attachmentEntity.setFileSize(attachment.getSize());
            attachmentEntity.setSortOrder(nextSortOrder++);
            attachmentEntity.setActive(Boolean.TRUE);
            attachmentEntity.setCreatedBy(user);
            attachmentEntity.setUpdatedBy(user);
            attachmentEntity.setCreatedDate(now);
            attachmentEntity.setUpdatedDate(now);
            entity.addAttachment(attachmentEntity);
        }
    }

    private void recalculateTotals(PurchaseOrderEntity entity) {
        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal subTotalThb = BigDecimal.ZERO;

        for (PurchaseOrderDetailEntity detail : entity.getItems()) {
            BigDecimal quantity = defaultIfNull(detail.getQuantity());
            BigDecimal supplierUnitPrice = defaultIfNull(detail.getSupplierUnitPrice());
            BigDecimal supplierShippingCost = defaultIfNull(detail.getSupplierShippingCost());
            BigDecimal supplierTotalUnitCost = calculateSupplierTotalUnitCost(
                    detail, supplierUnitPrice, supplierShippingCost, null);

            detail.setQuantity(quantity);
            detail.setSupplierUnitPrice(supplierUnitPrice);
            detail.setSupplierShippingCost(supplierShippingCost);
            detail.setSupplierTotalUnitCost(supplierTotalUnitCost);

            BigDecimal amountSupplierCurrency = supplierTotalUnitCost.multiply(quantity).setScale(2, RoundingMode.HALF_UP);
            BigDecimal amountThb = amountSupplierCurrency;
            detail.setAmountSupplierCurrency(amountSupplierCurrency);
            detail.setAmountThb(amountThb);

            subTotal = subTotal.add(amountSupplierCurrency);
            subTotalThb = subTotalThb.add(amountThb);
        }

        entity.setSubTotal(subTotal.setScale(2, RoundingMode.HALF_UP));
        entity.setSubTotalThb(subTotalThb.setScale(2, RoundingMode.HALF_UP));
        entity.setGrandTotal(entity.getSubTotal());
        entity.setGrandTotalThb(entity.getSubTotalThb());
        purchaseOrderCbmService.recalculateTotal(entity);
    }

    private boolean shouldRestoreSalesOrderProcurementStatus(PurchaseOrderEntity entity) {
        if (entity.getSalesOrder() == null) {
            return false;
        }
        return purchaseOrderRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(entity.getSalesOrder().getSalesOrderNo()).stream()
                .filter(item -> !StringUtils.equals(item.getPurchaseOrderNo(), entity.getPurchaseOrderNo()))
                .noneMatch(item -> item.getStatus() != PurchaseOrderStatus.CANCELLED);
    }

    private PurchaseOrderDocumentDto buildPurchaseOrderDocumentDto(PurchaseOrderEntity purchaseOrderEntity, Boolean isCopy) {
        PurchaseOrderDocumentDto dto = new PurchaseOrderDocumentDto();
        dto.setDocNo(purchaseOrderEntity.getPurchaseOrderNo());
        dto.setDocDate(purchaseOrderEntity.getDocDate() != null ? purchaseOrderEntity.getDocDate().format(DateUtil.DD_MM_YY) : null);
        dto.setIsCopy(isCopy);
        dto.setSupplierName(purchaseOrderEntity.getSupplierNameSnapshot());
        dto.setSupplierAddress(purchaseOrderEntity.getSupplierAddressSnapshot());
        dto.setSupplierContact(purchaseOrderEntity.getSupplierContactSnapshot());
        dto.setSupplierPhone(purchaseOrderEntity.getSupplierContactNoSnapshot());
        dto.setRemark(purchaseOrderEntity.getRemark());
        dto.setTotalAmount(defaultIfNull(purchaseOrderEntity.getGrandTotal()));
        dto.setDiscount(BigDecimal.ZERO);
        dto.setFreight(BigDecimal.ZERO);
        dto.setSubTotal(defaultIfNull(purchaseOrderEntity.getSubTotal()));
        dto.setVat(BigDecimal.ZERO);
        dto.setGrandTotal(defaultIfNull(purchaseOrderEntity.getGrandTotal()));
        dto.setPaymentTerm(buildPaymentTermLabel(purchaseOrderEntity.getPaymentTerm().getId().getCode()));
        dto.setDepositAmount(
                purchaseOrderEntity.getPaymentSchedules().stream()
                        .filter(Objects::nonNull)
                        .min(Comparator.comparing(
                                PurchaseOrderPaymentScheduleEntity::getInstallmentNo,
                                Comparator.nullsLast(Integer::compareTo)
                        ))
                        .map(PurchaseOrderPaymentScheduleEntity::getExpectedAmount)
                        .map(this::defaultIfNull)
                        .orElse(BigDecimal.ZERO)
        );
        dto.setSalesId(
                purchaseOrderEntity.getSalesOrder() != null && purchaseOrderEntity.getSalesOrder().getSales() != null
                        ? purchaseOrderEntity.getSalesOrder().getSales().getEmployeeId()
                        : null
        );
        dto.setShippingType(
                purchaseOrderEntity.getSupplierShipping() != null && purchaseOrderEntity.getSupplierShipping().getShippingMethod() != null
                        ? purchaseOrderEntity.getSupplierShipping().getShippingMethod().name()
                        : null
        );
        dto.setShippingLabel(getShippingMethodLabel(purchaseOrderEntity.getShippingMethodSnapshot()));
        dto.setShippingLocation(resolveShippingLocation(purchaseOrderEntity));
        dto.setShippingAddress(resolveShippingAddress(purchaseOrderEntity));
        dto.setShippingRemark(purchaseOrderEntity.getSupplierShipping().getRemark());
        dto.setCarCode(purchaseOrderEntity.getCarCodeSnapshot());
        dto.setProcurementName(resolveProcurementName(purchaseOrderEntity));
        dto.setProcurementMobileNo(resolveProcurementMobileNo(purchaseOrderEntity));
        dto.setLeadTime(purchaseOrderEntity.getProductionLeadTimeDay() != null ? String.valueOf(purchaseOrderEntity.getProductionLeadTimeDay()) : "");
        dto.setDueDate(resolveDueDate(purchaseOrderEntity));
        dto.setSalesOrderNo(purchaseOrderEntity.getSalesOrder() != null ? purchaseOrderEntity.getSalesOrder().getSalesOrderNo() : null);
        dto.setItems(getPurchaseOrderItemDocumentDtos(purchaseOrderEntity));
        return dto;
    }

    private String resolveSupplierAddressSnapshot(SupplierEntity supplier) {
        return StringUtils.firstNonBlank(
                StringUtils.trimToNull(supplier.getFullAddress()),
                buildSupplierAddressFallback(supplier)
        );
    }

    private String buildSupplierAddressFallback(SupplierEntity supplier) {
        return String.join(" ",
                Arrays.stream(new String[]{
                        supplier.getDetailAddress(),
                        supplier.getStreet(),
                        supplier.getDistrict(),
                        supplier.getCity(),
                        supplier.getProvince(),
                        supplier.getPostalCode(),
                        supplier.getCountryCode()
                }).filter(StringUtils::isNotBlank).toArray(String[]::new)
        ).trim();
    }

    private String resolveSupplierContactName(SupplierEntity supplier) {
        return resolveDefaultSupplierContact(supplier).map(SupplierContactEntity::getContactName).orElse(null);
    }

    private String resolveSupplierContactNumber(SupplierEntity supplier) {
        return resolveDefaultSupplierContact(supplier).map(SupplierContactEntity::getContactNumber).orElse(null);
    }

    private Optional<SupplierContactEntity> resolveDefaultSupplierContact(SupplierEntity supplier) {
        return supplier.getContacts().stream()
                .filter(item -> Boolean.TRUE.equals(item.getIsDefault()))
                .findFirst()
                .or(() -> supplier.getContacts().stream().findFirst());
    }

    private BigDecimal defaultIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String snapshotOrDefault(String snapshot, String defaultValue) {
        return snapshot == null ? defaultValue : StringUtils.trimToNull(snapshot);
    }

    private SystemConfigEntity resolveSupplierPaymentTerm(String paymentTerm) throws InvalidRequestException {
        String paymentTermCode = StringUtils.trimToNull(paymentTerm);
        if (paymentTermCode == null) {
            return null;
        }
        SystemConfigEntity config = systemConfigService.getConfigEntity(
                SystemConstant.SUPPLIER_PAYMENT_TERM,
                paymentTermCode
        );
        if (config == null) {
            throw new InvalidRequestException("Supplier payment term " + paymentTermCode + " not found.");
        }
        return config;
    }

    private List<PurchaseOrderItemDocumentDto> getPurchaseOrderItemDocumentDtos(PurchaseOrderEntity purchaseOrderEntity) {
        List<PurchaseOrderItemDocumentDto> itemDocuments = new ArrayList<>();
        for (PurchaseOrderDetailEntity detail : purchaseOrderEntity.getItems()) {
            PurchaseOrderItemDocumentDto item = new PurchaseOrderItemDocumentDto();
            if (StringUtils.isNotBlank(detail.getImageUrl())) {
                item.setImage(loadImageAsInputStream(detail.getImageUrl()));
            }
            item.setNo(detail.getLineNo());
            item.setName(detail.getName());
            item.setType(detail.getType());
            item.setCapacity(detail.getCapacity());
            item.setSize(detail.getSize());
            item.setSpec(detail.getSpec());
            item.setPrice(detail.getSupplierTotalUnitCost());
            item.setQuantity(detail.getQuantity());
            item.setAmount(detail.getAmountSupplierCurrency());
            itemDocuments.add(item);
        }
//        while (itemDocuments.size() < 2) {
//            itemDocuments.add(new PurchaseOrderItemDocumentDto());
//        }
        return itemDocuments;
    }

    private InputStream loadImageAsInputStream(String imageUrl) {
        try {
            String fileName = RfqAttachmentUtil.extractFileName(imageUrl);
            if (StringUtils.isNotBlank(fileName)) {
                InputStream localFile = fileStorageService.openUploadedFile(fileName);
                if (localFile != null) {
                    return localFile;
                }
            }
            return new URL(imageUrl).openStream();
        } catch (Exception e) {
            log.warn("Cannot load image from url: {}", imageUrl, e);
            return null;
        }
    }

    private String resolveSalesName(PurchaseOrderEntity purchaseOrderEntity) {
        if (purchaseOrderEntity.getSalesOrder() == null || purchaseOrderEntity.getSalesOrder().getSales() == null) {
            return null;
        }
        EmployeeEntity sales = purchaseOrderEntity.getSalesOrder().getSales();
        return format(sales);
    }

    private String resolveSalesMobileNo(PurchaseOrderEntity purchaseOrderEntity) {
        if (purchaseOrderEntity.getSalesOrder() == null || purchaseOrderEntity.getSalesOrder().getSales() == null) {
            return null;
        }
        return purchaseOrderEntity.getSalesOrder().getSales().getPhoneNumber();
    }

    private String resolveProcurementName(PurchaseOrderEntity purchaseOrderEntity) {
        if (purchaseOrderEntity.getCreatedBy() == null) {
            return null;
        }
        if (purchaseOrderEntity.getCreatedBy().getEmployeeEntity() != null) {
            EmployeeEntity employee = purchaseOrderEntity.getCreatedBy().getEmployeeEntity();
            return format(employee);
        }
        return StringUtils.defaultIfBlank(purchaseOrderEntity.getCreatedBy().getDisplayName(), purchaseOrderEntity.getCreatedBy().getUsername());
    }

    private String resolveProcurementMobileNo(PurchaseOrderEntity purchaseOrderEntity) {
        if (purchaseOrderEntity.getCreatedBy() == null || purchaseOrderEntity.getCreatedBy().getEmployeeEntity() == null) {
            return null;
        }
        return purchaseOrderEntity.getCreatedBy().getEmployeeEntity().getPhoneNumber();
    }

    private String resolveShippingLocation(PurchaseOrderEntity purchaseOrderEntity) {
        ShippingLocationEntity snapshotLocation = resolveSnapshotShippingLocation(purchaseOrderEntity);
        if (snapshotLocation != null) {
            return StringUtils.defaultIfBlank(snapshotLocation.getName(), snapshotLocation.getAddress());
        }
        if (purchaseOrderEntity.getSupplierShipping() == null || purchaseOrderEntity.getSupplierShipping().getDestinations() == null) {
            return null;
        }
        return purchaseOrderEntity.getSupplierShipping().getDestinations().stream()
                .filter(item -> Boolean.TRUE.equals(item.getActive()))
                .sorted(Comparator.comparing(item -> Optional.ofNullable(item.getSortOrder()).orElse(0)))
                .map(item -> StringUtils.defaultIfBlank(item.getDestinationName(), item.getFullAddress()))
                .filter(StringUtils::isNotBlank)
                .reduce((left, right) -> left + ", " + right)
                .orElse(null);
    }

    private String resolveShippingAddress(PurchaseOrderEntity purchaseOrderEntity) {
        ShippingLocationEntity snapshotLocation = resolveSnapshotShippingLocation(purchaseOrderEntity);
        if (snapshotLocation != null) {
            return snapshotLocation.getAddress();
        }
        if (purchaseOrderEntity.getSupplierShipping() == null || purchaseOrderEntity.getSupplierShipping().getDestinations() == null) {
            return null;
        }
        return purchaseOrderEntity.getSupplierShipping().getDestinations().stream()
                .filter(item -> Boolean.TRUE.equals(item.getActive()))
                .sorted(Comparator.comparing(item -> Optional.ofNullable(item.getSortOrder()).orElse(0)))
                .map(SupplierShippingDestinationEntity::getFullAddress)
                .filter(StringUtils::isNotBlank)
                .reduce((left, right) -> left + "\n" + right)
                .orElse(null);
    }

    private ShippingLocationEntity resolveSnapshotShippingLocation(PurchaseOrderEntity purchaseOrderEntity) {
        Long routeId = purchaseOrderEntity.getSupplierShippingRouteIdSnapshot();
        if (routeId == null) {
            return null;
        }
        return supplierShippingRouteRepository.findById(routeId)
                .map(SupplierShippingRouteEntity::getShippingRoute)
                .map(ShippingRouteEntity::getOriginLocation)
                .orElse(null);
    }

    private String resolveDueDate(PurchaseOrderEntity purchaseOrderEntity) {
        if (purchaseOrderEntity.getDocDate() == null) {
            return null;
        }
        int configuredDays = resolvePurchaseOrderDueDateDays();
        int productionDays = Optional.ofNullable(purchaseOrderEntity.getProductionLeadTimeDay()).orElse(0);
        return purchaseOrderEntity.getDocDate()
                .plusDays((long) configuredDays + productionDays)
                .format(DateUtil.DD_MM_YY);
    }

    private int resolvePurchaseOrderDueDateDays() {
        SystemConfigEntity config = systemConfigService.getConfigEntity(
                SystemConstant.PURCHASE_ORDER,
                PURCHASE_ORDER_PREPARE_DOC_DATE_CODE
        );
        if (config == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(StringUtils.trimToEmpty(config.getNameTh())));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private PurchaseOrderDto mapToDto(PurchaseOrderEntity entity) {
        PurchaseOrderDto dto = new PurchaseOrderDto();
        dto.setPurchaseOrderNo(entity.getPurchaseOrderNo());
        dto.setSalesOrderNo(entity.getSalesOrder() != null ? entity.getSalesOrder().getSalesOrderNo() : null);
        dto.setSalesName(resolveSalesName(entity));
        dto.setProcurementName(resolveProcurementName(entity));
        dto.setDeliveryDate(entity.getSalesOrder() != null && entity.getSalesOrder().getDeliveryDate() != null
                ? entity.getSalesOrder().getDeliveryDate().format(DateUtil.DD_MM_YY)
                : null);
        dto.setDocDate(entity.getDocDate() != null ? entity.getDocDate().format(DateUtil.DD_MM_YY) : null);
        dto.setPoMonth(entity.getPoMonth());
        dto.setProductionLeadTimeDay(entity.getProductionLeadTimeDay());
        dto.setShippingLeadTimeDay(entity.getShippingLeadTimeDay());
        dto.setStatus(entity.getStatus());
        dto.setStatusProfile(DocumentStatusResolver.resolvePurchaseOrder(entity.getStatus()));
        dto.setCurrency(entity.getCurrency());
        dto.setSupplier(supplierMapper.toDto(entity.getSupplier()));
        dto.setSupplierShipping(buildSupplierShippingDto(entity.getSupplierShipping()));
        dto.setPaymentTerm(systemConfigMapper.toDto(entity.getPaymentTerm()));
        dto.setSubTotal(entity.getSubTotal());
        dto.setSubTotalThb(entity.getSubTotalThb());
        dto.setGrandTotal(entity.getGrandTotal());
        dto.setGrandTotalThb(entity.getGrandTotalThb());
        dto.setPaymentStatus(entity.getPaymentStatus());
        dto.setPaidTotal(entity.getPaidTotal());
        dto.setPaidTotalThb(entity.getPaidTotalThb());
        dto.setOutstandingTotal(entity.getOutstandingTotal());
        dto.setOutstandingTotalThb(entity.getOutstandingTotalThb());
        dto.setTotalCbm(entity.getTotalCbm());
        dto.setRemark(entity.getRemark());
        dto.setLateStartReason(entity.getLateStartReason());
        dto.setStartRunOverrideReason(entity.getStartRunOverrideReason());
        dto.setProductionStartedDate(entity.getProductionStartedDate());
        dto.setProductionExpectedEndDate(entity.getProductionExpectedEndDate());
        dto.setProductionCompletedDate(entity.getProductionCompletedDate());
        dto.setRevNo(entity.getRevNo());
        dto.setSupplierNameSnapshot(entity.getSupplierNameSnapshot());
        dto.setSupplierAddressSnapshot(entity.getSupplierAddressSnapshot());
        dto.setSupplierContactSnapshot(entity.getSupplierContactSnapshot());
        dto.setSupplierPhoneSnapshot(entity.getSupplierPhoneSnapshot());
        dto.setSupplierContactNoSnapshot(entity.getSupplierContactNoSnapshot());
        dto.setShippingMethodSnapshot(entity.getShippingMethodSnapshot());
        dto.setCarCodeSnapshot(entity.getCarCodeSnapshot());
        dto.setContainerSizeSnapshot(entity.getContainerSizeSnapshot());
        dto.setSupplierShippingRouteIdSnapshot(entity.getSupplierShippingRouteIdSnapshot());
        dto.setSupplierShippingRouteCodeSnapshot(entity.getSupplierShippingRouteCodeSnapshot());
        dto.setSupplierShippingRouteOriginSnapshot(entity.getSupplierShippingRouteOriginSnapshot());
        dto.setSupplierShippingRouteDestinationSnapshot(entity.getSupplierShippingRouteDestinationSnapshot());
        dto.setCreatedBy(userMapper.toDto(entity.getCreatedBy()));
        dto.setUpdatedBy(userMapper.toDto(entity.getUpdatedBy()));

        List<PurchaseOrderAttachmentDto> attachments = new ArrayList<>();
        for (PurchaseOrderAttachmentEntity attachment : entity.getAttachments()) {
            if (!Boolean.TRUE.equals(attachment.getActive())) {
                continue;
            }
            PurchaseOrderAttachmentDto attachmentDto = new PurchaseOrderAttachmentDto();
            attachmentDto.setId(attachment.getId());
            attachmentDto.setPurchaseOrderNo(entity.getPurchaseOrderNo());
            attachmentDto.setPurchaseOrderPaymentId(attachment.getPurchaseOrderPayment() == null
                    ? null
                    : attachment.getPurchaseOrderPayment().getId());
            attachmentDto.setDocumentType(Optional.ofNullable(attachment.getDocumentType())
                    .orElse(PurchaseOrderAttachmentDocumentType.OTHER));
            attachmentDto.setFileName(attachment.getFileName());
            attachmentDto.setOriginalFileName(attachment.getOriginalFileName());
            attachmentDto.setFileUrl(attachment.getFileUrl());
            attachmentDto.setContentType(attachment.getContentType());
            attachmentDto.setFileSize(attachment.getFileSize());
            attachmentDto.setRemark(attachment.getRemark());
            attachmentDto.setSortOrder(attachment.getSortOrder());
            attachments.add(attachmentDto);
        }
        dto.setAttachments(attachments);

        Map<Long, String> rfqIdByDetailId = requestPriceDetailRepository.findAllById(
                        entity.getItems().stream()
                                .map(PurchaseOrderDetailEntity::getRfqDetailId)
                                .filter(Objects::nonNull)
                                .collect(java.util.stream.Collectors.toSet())
                ).stream()
                .filter(rfqDetail -> rfqDetail.getRequestPriceHeader() != null)
                .collect(java.util.stream.Collectors.toMap(
                        RfqDetailEntity::getId,
                        rfqDetail -> rfqDetail.getRequestPriceHeader().getId()
                ));

        List<PurchaseOrderDetailDto> items = new ArrayList<>();
        for (PurchaseOrderDetailEntity detail : entity.getItems()) {
            PurchaseOrderDetailDto item = new PurchaseOrderDetailDto();
            item.setId(detail.getId());
            item.setSalesOrderDetailId(detail.getSalesOrderDetail() != null ? detail.getSalesOrderDetail().getId() : null);
            item.setLineNo(detail.getLineNo());
            item.setName(detail.getName());
            item.setType(detail.getType());
            item.setCapacity(detail.getCapacity());
            item.setSize(detail.getSize());
            item.setSpec(detail.getSpec());
            item.setQuantity(detail.getQuantity());
            item.setSupplierCurrency(detail.getSupplierCurrency());
            item.setSupplierUnitPrice(detail.getSupplierUnitPrice());
            item.setSupplierShippingCost(detail.getSupplierShippingCost());
            item.setSupplierTotalUnitCost(detail.getSupplierTotalUnitCost());
            item.setAmountSupplierCurrency(detail.getAmountSupplierCurrency());
            item.setAmountThb(detail.getAmountThb());
            item.setImageUrl(detail.getImageUrl());
            item.setRfqId(rfqIdByDetailId.get(detail.getRfqDetailId()));
            item.setRfqDetailId(detail.getRfqDetailId());
            item.setRfqTierId(detail.getRfqTierId());
            item.setRfqTierSplitId(detail.getRfqTierSplitId());
            item.setQuotationDetailId(detail.getQuotationDetailId());
            item.setShippingMethod(detail.getShippingMethod());
            item.setSupplierQuoteTierId(detail.getSupplierQuoteTierId());
            item.setLineType(detail.getLineType());
            item.setPackages(detail.getPackages().stream().map(purchaseOrderCbmService::toDto).toList());
            item.setComponents(detail.getComponents().stream().map(component -> {
                PurchaseOrderDetailComponentDto componentDto = new PurchaseOrderDetailComponentDto();
                componentDto.setId(component.getId());
                componentDto.setSourceQuoteDetailPackageId(component.getSourceQuoteDetailPackageId());
                componentDto.setComponentCode(component.getComponentCode());
                componentDto.setComponentName(component.getComponentName());
                componentDto.setSpecification(component.getSpecification());
                componentDto.setQuantityPerItem(component.getQuantityPerItem());
                componentDto.setTotalQuantity(defaultIfNull(detail.getQuantity()).multiply(defaultIfNull(component.getQuantityPerItem())));
                componentDto.setUnit(component.getUnit());
                componentDto.setRemark(component.getRemark());
                componentDto.setSortOrder(component.getSortOrder());
                return componentDto;
            }).toList());
            items.add(item);
        }
        dto.setItems(items);
        dto.setDeliveries(purchaseOrderDeliveryRepository.findAllByPurchaseOrder_PurchaseOrderNo(entity.getPurchaseOrderNo())
                .stream()
                .map(delivery -> {
                    PurchaseOrderDeliveryDto deliveryDto = PurchaseOrderDeliveryMapper.toDto(delivery, userRepository);
                    deliveryDto.setSupplierShipping(buildSupplierShippingDto(delivery.getSupplierShipping()));
                    return deliveryDto;
                })
                .toList());
        return dto;
    }

    private String resolvePoMonth(List<SalesOrderDetailEntity> sourceItems) {
        if (sourceItems == null || sourceItems.isEmpty()) {
            return null;
        }

        Set<Long> rfqDetailIds = sourceItems.stream()
                .map(SalesOrderDetailEntity::getRfqDetailId)
                .filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        if (rfqDetailIds.isEmpty()) {
            return null;
        }

        Map<Long, RfqDetailEntity> rfqDetailsById = requestPriceDetailRepository.findAllById(rfqDetailIds).stream()
                .collect(java.util.stream.Collectors.toMap(RfqDetailEntity::getId, detail -> detail));
        return sourceItems.stream()
                .map(SalesOrderDetailEntity::getRfqDetailId)
                .map(rfqDetailsById::get)
                .filter(Objects::nonNull)
                .map(RfqDetailEntity::getRequestPriceHeader)
                .filter(Objects::nonNull)
                .map(RfqHeaderEntity::getRequestedDate)
                .filter(Objects::nonNull)
                .findFirst()
                .map(requestedDate -> requestedDate.withZoneSameInstant(DateUtil.getTimeZone())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM")))
                .orElse(null);
    }

    private Integer defaultRevNo(Integer revNo) {
        return revNo == null ? 0 : revNo;
    }

    private SupplierShippingDto buildSupplierShippingDto(SupplierShippingEntity entity) {
        if (entity == null) {
            return null;
        }

        SupplierShippingDto dto = supplierMapper.toDto(entity);
        List<SupplierShippingDestinationDto> destinations = new ArrayList<>();
        if (entity.getDestinations() != null) {
            entity.getDestinations().stream()
                    .filter(item -> Boolean.TRUE.equals(item.getActive()))
                    .sorted(Comparator
                            .comparing(SupplierShippingDestinationEntity::getSortOrder, Comparator.nullsLast(Integer::compareTo))
                            .thenComparing(SupplierShippingDestinationEntity::getId, Comparator.nullsLast(Long::compareTo)))
                    .forEach(item -> {
                        SupplierShippingDestinationDto destinationDto = supplierMapper.toDto(item);
                        destinationDto.setSupplierShippingId(entity.getId());
                        destinations.add(destinationDto);
                    });
        }
        dto.setDestinations(destinations);
        List<SupplierShippingRouteDto> routes = entity.getRoutes() == null
                ? List.of()
                : entity.getRoutes().stream()
                .filter(item -> Boolean.TRUE.equals(item.getActive()))
                .sorted(Comparator.comparing(SupplierShippingRouteEntity::getId,
                        Comparator.nullsLast(Long::compareTo)))
                .map(route -> {
                    SupplierShippingRouteDto routeDto = new SupplierShippingRouteDto();
                    routeDto.setId(route.getId());
                    routeDto.setSupplierShippingId(entity.getId());
                    routeDto.setSupplierShippingName(entity.getShippingName());
                    routeDto.setShippingMethod(entity.getShippingMethod());
                    routeDto.setShippingMode(entity.getShippingMode());
                    routeDto.setCarCode(entity.getCarCode());
                    routeDto.setShippingRouteId(route.getShippingRoute() == null ? null : route.getShippingRoute().getId());
                    routeDto.setRouteCode(route.getShippingRoute() == null ? null : route.getShippingRoute().getRouteCode());
                    routeDto.setOriginLocationId(route.getShippingRoute() == null || route.getShippingRoute().getOriginLocation() == null
                            ? null : route.getShippingRoute().getOriginLocation().getId());
                    routeDto.setOriginLocationName(route.getShippingRoute() == null || route.getShippingRoute().getOriginLocation() == null
                            ? null : route.getShippingRoute().getOriginLocation().getName());
                    routeDto.setOriginLocationAddress(route.getShippingRoute() == null || route.getShippingRoute().getOriginLocation() == null
                            ? null : route.getShippingRoute().getOriginLocation().getAddress());
                    routeDto.setDestinationLocationId(route.getShippingRoute() == null || route.getShippingRoute().getDestinationLocation() == null
                            ? null : route.getShippingRoute().getDestinationLocation().getId());
                    routeDto.setDestinationLocationName(route.getShippingRoute() == null || route.getShippingRoute().getDestinationLocation() == null
                            ? null : route.getShippingRoute().getDestinationLocation().getName());
                    routeDto.setCurrency(route.getCurrency());
                    routeDto.setBaseCost(route.getBaseCost());
                    routeDto.setLeadTimeDayMin(route.getLeadTimeDayMin());
                    routeDto.setLeadTimeDayMax(route.getLeadTimeDayMax());
                    routeDto.setEffectiveFrom(route.getEffectiveFrom());
                    routeDto.setEffectiveTo(route.getEffectiveTo());
                    routeDto.setRemark(route.getRemark());
                    routeDto.setActive(route.getActive());
                    return routeDto;
                })
                .toList();
        dto.setRoutes(routes);
        return dto;
    }

    private Map<String, Object> buildPurchaseOrderSnapshot(PurchaseOrderEntity entity) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("purchaseOrderNo", entity.getPurchaseOrderNo());
        snapshot.put("salesOrderNo", entity.getSalesOrder() != null ? entity.getSalesOrder().getSalesOrderNo() : null);
        snapshot.put("supplierId", entity.getSupplier() != null ? entity.getSupplier().getId() : null);
        snapshot.put("supplierShippingId", entity.getSupplierShipping() != null ? entity.getSupplierShipping().getId() : null);
        snapshot.put("shippingMethodSnapshot", entity.getShippingMethodSnapshot());
        snapshot.put("shippingMode", ShippingMethodUtil.getShippingMode(entity.getShippingMethodSnapshot()));
        snapshot.put("carCodeSnapshot", entity.getCarCodeSnapshot());
        snapshot.put("shippingMethod", entity.getSupplierShipping() != null && entity.getSupplierShipping().getShippingMethod() != null
                ? entity.getSupplierShipping().getShippingMethod().name()
                : null);
        snapshot.put("status", entity.getStatus() != null ? entity.getStatus().name() : null);
        snapshot.put("docDate", entity.getDocDate() != null ? entity.getDocDate().toString() : null);
        snapshot.put("productionLeadTimeDay", entity.getProductionLeadTimeDay());
        snapshot.put("shippingLeadTimeDay", entity.getShippingLeadTimeDay());
        snapshot.put("paymentTerm", entity.getPaymentTerm() != null && entity.getPaymentTerm().getId() != null
                ? entity.getPaymentTerm().getId().getCode() : null);
        snapshot.put("currency", entity.getCurrency() != null ? entity.getCurrency().name() : null);
        snapshot.put("subTotal", entity.getSubTotal());
        snapshot.put("subTotalThb", entity.getSubTotalThb());
        snapshot.put("grandTotal", entity.getGrandTotal());
        snapshot.put("grandTotalThb", entity.getGrandTotalThb());
        snapshot.put("paymentStatus", entity.getPaymentStatus());
        snapshot.put("paidTotal", entity.getPaidTotal());
        snapshot.put("outstandingTotal", entity.getOutstandingTotal());
        snapshot.put("totalCbm", entity.getTotalCbm());
        snapshot.put("remark", entity.getRemark());
        snapshot.put("lateStartReason", entity.getLateStartReason());
        snapshot.put("startRunOverrideReason", entity.getStartRunOverrideReason());
        snapshot.put("itemCount", entity.getItems() != null ? entity.getItems().size() : 0);
        return snapshot;
    }

    private void recordCreatePurchaseOrderActivity(PurchaseOrderEntity entity, String userId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("purchaseOrderNo", entity.getPurchaseOrderNo());
        detail.put("salesOrderNo", entity.getSalesOrder() != null ? entity.getSalesOrder().getSalesOrderNo() : null);
        detail.put("supplierId", entity.getSupplier() != null ? entity.getSupplier().getId() : null);
        detail.put("supplierShippingId", entity.getSupplierShipping() != null ? entity.getSupplierShipping().getId() : null);
        detail.put("shippingMethodSnapshot", entity.getShippingMethodSnapshot());
        detail.put("shippingMode", ShippingMethodUtil.getShippingMode(entity.getShippingMethodSnapshot()));
        detail.put("carCodeSnapshot", entity.getCarCodeSnapshot());
        detail.put("shippingMethod", entity.getSupplierShipping() != null ? entity.getSupplierShipping().getShippingMethod() : null);
        detail.put("status", entity.getStatus());
        detail.put("currency", entity.getCurrency());
        detail.put("subTotal", entity.getSubTotal());
        detail.put("subTotalThb", entity.getSubTotalThb());
        detail.put("itemCount", entity.getItems() != null ? entity.getItems().size() : 0);

        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                entity.getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.CREATE,
                ActivitySource.API,
                "สร้างใบสั่งซื้อเลขที่ " + entity.getPurchaseOrderNo(),
                detail
        );
    }

    private void recordSalesOrderProcurementCreatedActivity(SalesOrderEntity salesOrder, PurchaseOrderEntity purchaseOrder, String userId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("salesOrderNo", salesOrder.getSalesOrderNo());
        detail.put("procurementStatus", salesOrder.getProcurementStatus());
        detail.put("purchaseOrderNo", purchaseOrder.getPurchaseOrderNo());
        detail.put("supplierId", purchaseOrder.getSupplier() != null ? purchaseOrder.getSupplier().getId() : null);
        detail.put("supplierShippingId", purchaseOrder.getSupplierShipping() != null ? purchaseOrder.getSupplierShipping().getId() : null);

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                salesOrder.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.STATUS_CHANGE,
                ActivitySource.API,
                "สร้าง Purchase Order จากใบยืนยันสั่งซื้อเลขที่ " + salesOrder.getSalesOrderNo(),
                detail
        );
    }

    private void recordUpdatePurchaseOrderActivity(PurchaseOrderEntity entity, String userId, Map<String, Object> before) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("before", before);
        detail.put("after", buildPurchaseOrderSnapshot(entity));
        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                entity.getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.API,
                "แก้ไขใบสั่งซื้อเลขที่ " + entity.getPurchaseOrderNo(),
                detail
        );
    }

    private void recordPurchaseOrderStatusChangeActivity(
            PurchaseOrderEntity entity,
            String userId,
            PurchaseOrderStatus beforeStatus,
            PurchaseOrderStatus afterStatus,
            String summary
    ) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", beforeStatus != null ? beforeStatus.name() : null);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", afterStatus != null ? afterStatus.name() : null);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("before", before);
        detail.put("after", after);

        activityHistoryService.record(
                ActivityEntityType.PURCHASE_ORDER,
                entity.getPurchaseOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.STATUS_CHANGE,
                ActivitySource.API,
                summary,
                detail
        );
    }

    private void recordSalesOrderProcurementStatusChangeActivity(
            SalesOrderEntity salesOrder,
            PurchaseOrderEntity purchaseOrder,
            String userId,
            ProcurementStatus beforeStatus,
            ProcurementStatus afterStatus,
            String summary
    ) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("procurementStatus", beforeStatus != null ? beforeStatus.name() : null);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("procurementStatus", afterStatus != null ? afterStatus.name() : null);
        after.put("purchaseOrderNo", purchaseOrder.getPurchaseOrderNo());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("before", before);
        detail.put("after", after);

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                salesOrder.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.STATUS_CHANGE,
                ActivitySource.API,
                summary,
                detail
        );
    }

    private String buildPaymentTermLabel(String code) {
        if (code.startsWith("DEP50")) {
            return "Dep 50%";
        } else if (code.startsWith("DEP_30")) {
            return "Dep 30%";
        } else if (code.startsWith("DEP_40")) {
            return "Dep 40%";
        } else {
            return "Full payment";
        }
    }
}
