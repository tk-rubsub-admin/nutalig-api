package com.nutalig.service;

import com.nutalig.constant.*;
import com.nutalig.config.LineConfiguration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.controller.file.response.UploadFileResponse;
import com.nutalig.controller.invoice.request.CreateInvoiceRequest;
import com.nutalig.controller.invoice.request.SearchInvoiceRequest;
import com.nutalig.controller.invoice.request.UpdateInvoiceRequest;
import com.nutalig.controller.invoice.request.InvoiceStatusChangeRequest;
import com.nutalig.controller.invoice.request.RejectInvoiceRequiredApproveRequest;
import com.nutalig.controller.invoice.response.InvoiceAwaitingValidationResponse;
import com.nutalig.controller.request.DocumentRequest;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;
import com.nutalig.dto.InvoiceDetailDto;
import com.nutalig.dto.InvoiceDto;
import com.nutalig.dto.InvoicePaymentDto;
import com.nutalig.dto.InvoicePaymentSlipFileDto;
import com.nutalig.dto.InvoicePendingPaymentDto;
import com.nutalig.dto.QuotationCustomerSnapshotDto;
import com.nutalig.dto.SystemConfigDto;
import com.nutalig.dto.document.DownloadDocumentDto;
import com.nutalig.dto.document.InvoiceDocumentDto;
import com.nutalig.dto.document.InvoiceItemDocumentDto;
import com.nutalig.entity.*;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.mapper.CustomerMapper;
import com.nutalig.mapper.EmployeeMapper;
import com.nutalig.mapper.UserMapper;
import com.nutalig.mapper.SystemConfigMapper;
import com.nutalig.repository.InvoiceRepository;
import com.nutalig.repository.InvoicePaymentAttachmentRepository;
import com.nutalig.repository.InvoicePaymentRepository;
import com.nutalig.repository.RequestPriceHeaderRepository;
import com.nutalig.repository.ReceiptRepository;
import com.nutalig.repository.SalesOrderRepository;
import com.nutalig.repository.UserRepository;
import com.nutalig.repository.SystemConfigRepository;
import com.nutalig.security.JwtUtil;
import com.nutalig.utils.DateUtil;
import com.nutalig.utils.DocumentStatusResolver;
import com.nutalig.utils.PdfMergeUtil;
import com.nutalig.utils.ThaiBahtText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;

import static com.nutalig.constant.BusinessConstant.DocumentPrefix.INVOICE_PREFIX;
import static com.nutalig.constant.SystemConstant.REPORT_ROW;
import static com.nutalig.repository.specification.InvoiceSpecification.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class InvoiceService {
    private static final String CLAIM_ACTION = "action";
    private static final String CLAIM_PAYMENT_ID = "paymentId";
    private static final String ACTION_AWAITING_VALIDATION_VIEW = "awaiting-validation-view";
    private static final String AWAITING_VALIDATION_SUBJECT_SEPARATOR = "|";
    private static final long AWAITING_VALIDATION_TOKEN_EXPIRATION_SECONDS = 24 * 60 * 60;
    private static final String PUBLIC_TOKEN_ACTOR = "PUBLIC_TOKEN";
    private static final String ACCOUNTING_ADMIN_POSITION_CODE = "ACCOUNTING_ADMIN";
    private static final BigDecimal PARTIAL_PAYMENT_PROCUREMENT_THRESHOLD = new BigDecimal("0.85");

    private final GeneratedIdSequenceService generatedIdSequenceService;
    private final ActivityHistoryService activityHistoryService;
    private final SystemConfigService systemConfigService;
    private final ReportService reportService;
    private final FileStorageService fileStorageService;
    private final InvoicePaymentAttachmentRepository invoicePaymentAttachmentRepository;
    private final InvoicePaymentRepository invoicePaymentRepository;
    private final InvoiceRepository invoiceRepository;
    private final ReceiptRepository receiptRepository;
    private final SalesOrderRepository salesOrderRepository;
    private final SalesOrderService salesOrderService;
    private final CustomerAnnualSalesService customerAnnualSalesService;
    private final SalesPerformanceService salesPerformanceService;
    private final ApprovalService approvalService;
    private final RequestPriceHeaderRepository requestPriceHeaderRepository;
    private final SystemConfigRepository systemConfigRepository;
    private final UserRepository userRepository;
    private final CustomerMapper customerMapper;
    private final EmployeeMapper employeeMapper;
    private final UserMapper userMapper;
    private final SystemConfigMapper systemConfigMapper;
    private final ObjectMapper objectMapper;
    private final LineMessageService lineMessageService;
    private final LineConfiguration lineConfiguration;
    private final UserProfileService userProfileService;
    private final SalesOrderPaymentScheduleService salesOrderPaymentScheduleService;
    private final ProcurementNotificationService procurementNotificationService;

    @Transactional(rollbackFor = Exception.class)
    public InvoiceEntity createInvoice(CreateInvoiceRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        validateCreateRequest(request);
        SalesOrderEntity salesOrder = salesOrderRepository.findById(request.getSalesOrderNo())
                .orElseThrow(() -> new DataNotFoundException("Sales order " + request.getSalesOrderNo() + " not found."));
        if (salesOrder.getStatus() == SalesOrderStatus.CANCELLED) {
            throw new InvalidRequestException("Cancelled sales order cannot create an invoice");
        }
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        SalesOrderPaymentScheduleEntity paymentSchedule = request.getPaymentScheduleId() == null
                ? null
                : salesOrderPaymentScheduleService.resolveForInvoice(request.getPaymentScheduleId(), salesOrder.getSalesOrderNo());

        LocalDate docDate = request.getDocDate() != null ? request.getDocDate() : LocalDate.now(DateUtil.getTimeZone());
        LocalDate dueDate = request.getDueDate() != null
                ? request.getDueDate()
                : (salesOrder.getExpireDate() != null ? salesOrder.getExpireDate() : docDate.plusDays(7));
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        InvoiceEntity entity = new InvoiceEntity();
        entity.setInvoiceNo(generateInvoiceNo());
        entity.setSalesOrder(salesOrder);
        entity.setQuotationNo(resolveQuotationNo(salesOrder.getSalesOrderNo()));
        entity.setCustomerPurchaseOrderNo(StringUtils.defaultIfBlank(request.getCustomerPurchaseOrderNo(), salesOrder.getCustomerPurchaseOrderNo()));
        entity.setDocDate(docDate);
        entity.setDueDate(dueDate);
        entity.setDeliveryDate(request.getDeliveryDate());
        entity.setInstallmentNo(paymentSchedule == null ? resolveInstallmentNo(salesOrder, request) : paymentSchedule.getInstallmentNo());
        entity.setInstallmentCount(paymentSchedule == null ? resolveInstallmentCount(salesOrder, request)
                : salesOrder.getPaymentSchedules().size());
        entity.setCurrency(salesOrder.getCurrency());
        entity.setCustomer(salesOrder.getCustomer());
        entity.setCustomerAddress(salesOrder.getCustomerAddress());
        entity.setCustomerContact(salesOrder.getCustomerContact());
        entity.setSales(salesOrder.getSales());
        entity.setCoSalesId(salesOrder.getCoSalesId());
        entity.setSubTotal(defaultIfNull(salesOrder.getSubTotal()));
        entity.setDiscount(defaultIfNull(salesOrder.getDiscount()));
        entity.setFreight(defaultIfNull(salesOrder.getFreight()));
        entity.setAmount(defaultIfNull(salesOrder.getAmount()));
        entity.setCommission(defaultIfNull(salesOrder.getCommission()));
        entity.setVatRate(defaultIfNull(salesOrder.getVatRate()));
        entity.setVat(defaultIfNull(salesOrder.getVat()));
        entity.setGrandTotal(defaultIfNull(salesOrder.getGrandTotal()));
        entity.setPaidTotal(BigDecimal.ZERO);
        entity.setOutstandingTotal(defaultIfNull(salesOrder.getGrandTotal()));
        entity.setRemark(StringUtils.defaultIfBlank(request.getRemark(), salesOrder.getRemark()));
        entity.setRevNo(0);
        applyCustomerSnapshot(entity, salesOrder, request.getCustomerSnapshot());
        entity.setCustomerPaymentTerm(resolveCustomerPaymentTerm(StringUtils.defaultIfBlank(request.getCustomerPaymentTerm(),
                salesOrder.getCustomer() != null && salesOrder.getCustomer().getCustomerPaymentTerm() != null
                        ? salesOrder.getCustomer().getCustomerPaymentTerm().getId().getCode()
                        : null)));
        if (requiresPaymentTermApproval(entity.getCustomerPaymentTerm() == null ? null : entity.getCustomerPaymentTerm().getId().getCode())) {
            entity.setStatus(InvoiceStatus.DRAFT);
            entity.setRequiredApprove(Boolean.TRUE);
            entity.setRequiredApproveReason("ลูกค้าขอเปลี่ยนเงื่อนไขการชำระเงิน");
            entity.setRequiredApproveStatus(UrgentRequestStatus.PENDING_APPROVAL);
            entity.setRequestRequiredApprovedBy(user.getId());
            entity.setRequestRequiredApprovedDate(now);
        } else {
            entity.setStatus(InvoiceStatus.ISSUED);
            entity.setRequiredApprove(Boolean.FALSE);
        }
        entity.setSalesNameSnapshot(buildSalesNameSnapshot(salesOrder.getSales()));
        entity.setCreatedBy(user);
        entity.setUpdatedBy(user);
        entity.setCreatedDate(now);
        entity.setUpdatedDate(now);
        applySummaryOverride(entity, request);
        if (paymentSchedule != null) {
            boolean hasSummaryOverride = request.getSubTotal() != null || request.getDiscount() != null
                    || request.getAmount() != null || request.getVat() != null || request.getGrandTotal() != null;
            if (!hasSummaryOverride) {
                BigDecimal expectedSubTotal = defaultIfNull(paymentSchedule.getExpectedSubTotal());
                BigDecimal expectedVat = defaultIfNull(paymentSchedule.getExpectedVat());
                BigDecimal expected = defaultIfNull(paymentSchedule.getExpectedAmount());
                entity.setSubTotal(expectedSubTotal);
                entity.setDiscount(BigDecimal.ZERO);
                entity.setFreight(BigDecimal.ZERO);
                entity.setAmount(expectedSubTotal);
                entity.setVat(expectedVat);
                entity.setGrandTotal(expected);
                entity.setOutstandingTotal(expected);
            }
        }

        Map<Long, BigDecimal> requestedItemQuantities = new HashMap<>();
        if (request.getItems() != null) {
            boolean isLastInstallment = paymentSchedule != null
                    && Objects.equals(paymentSchedule.getInstallmentNo(), salesOrder.getPaymentSchedules().size());
            if (!isLastInstallment) {
                throw new InvalidRequestException("Invoice item quantities can only be changed for the last installment.");
            }

            Set<Long> salesOrderDetailIds = new HashSet<>();
            for (SalesOrderDetailEntity salesOrderItem : salesOrder.getItems()) {
                if (salesOrderItem.getId() != null) {
                    salesOrderDetailIds.add(salesOrderItem.getId());
                }
            }
            for (CreateInvoiceRequest.Item itemRequest : request.getItems()) {
                if (itemRequest == null || itemRequest.getSalesOrderDetailId() == null
                        || itemRequest.getQuantity() == null
                        || itemRequest.getQuantity().signum() <= 0) {
                    throw new InvalidRequestException("Each invoice item requires a positive quantity.");
                }
                if (!salesOrderDetailIds.contains(itemRequest.getSalesOrderDetailId())) {
                    throw new InvalidRequestException("One or more invoice items do not belong to this sales order.");
                }
                if (requestedItemQuantities.put(itemRequest.getSalesOrderDetailId(), itemRequest.getQuantity()) != null) {
                    throw new InvalidRequestException("Duplicate sales order detail id " + itemRequest.getSalesOrderDetailId());
                }
            }
        }

        int lineNo = 1;
        for (SalesOrderDetailEntity salesOrderItem : salesOrder.getItems()) {
            InvoiceDetailEntity detail = new InvoiceDetailEntity();
            detail.setInvoice(entity);
            detail.setSalesOrderDetail(salesOrderItem);
            detail.setLineNo(lineNo++);
            detail.setName(salesOrderItem.getName());
            detail.setType(salesOrderItem.getType());
            detail.setCapacity(salesOrderItem.getCapacity());
            detail.setSize(salesOrderItem.getSize());
            detail.setSpec(salesOrderItem.getSpec());
            detail.setUnitPrice(defaultIfNull(salesOrderItem.getUnitPrice()));
            BigDecimal quantity = requestedItemQuantities.getOrDefault(
                    salesOrderItem.getId(), defaultIfNull(salesOrderItem.getQuantity()));
            detail.setQuantity(quantity);
            detail.setAmount(requestedItemQuantities.containsKey(salesOrderItem.getId())
                    ? detail.getUnitPrice().multiply(quantity).setScale(2, RoundingMode.HALF_UP)
                    : defaultIfNull(salesOrderItem.getAmount()));
            detail.setImageUrl(salesOrderItem.getImageUrl());
            entity.addItem(detail);
        }

        entity.setPaymentSchedule(paymentSchedule);
        invoiceRepository.save(entity);
        salesOrder.setStatus(SalesOrderStatus.WAITING_PAYMENT);
        salesOrder.setUpdatedBy(user);
        salesOrder.setUpdatedDate(now);
        salesOrderRepository.save(salesOrder);
        if (paymentSchedule != null) {
            salesOrderPaymentScheduleService.recalculateStatuses(salesOrder.getSalesOrderNo());
        }
        if (requiresPaymentTermApproval(entity.getCustomerPaymentTerm() == null ? null : entity.getCustomerPaymentTerm().getId().getCode())) {
            try {
                approvalService.createInvoicePaymentTermApprovalRequest(entity, userId);
            } catch (Exception exception) {
                throw new InvalidRequestException("Cannot create invoice approval request: " + exception.getMessage());
            }
        }
        salesOrderService.recalculatePaymentSummary(salesOrder.getSalesOrderNo());
        recordCreateInvoiceActivity(entity, userId);
        return entity;
    }

    @Transactional(readOnly = true)
    public InvoiceDto getInvoiceById(String invoiceNo) throws DataNotFoundException {
        InvoiceEntity entity = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto updateInvoice(String invoiceNo, UpdateInvoiceRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        if (request == null) {
            throw new InvalidRequestException("Request is required");
        }

        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        if (!EnumSet.of(InvoiceStatus.DRAFT,InvoiceStatus.ISSUED, InvoiceStatus.PARTIALLY_PAID).contains(invoice.getStatus())) {
            throw new InvalidRequestException("Invoice status must be DRAFT, ISSUED or PARTIALLY_PAID.");
        }

        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        LocalDate beforeDeliveryDate = invoice.getDeliveryDate();
        LocalDate nextDeliveryDate = request.getDeliveryDate();
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        boolean shouldCreateRequiredApproveRequest = false;

        invoice.setDueDate(request.getDueDate());
        invoice.setDeliveryDate(nextDeliveryDate);
        if (request.getCustomerPaymentTerm() != null) {
            invoice.setCustomerPaymentTerm(resolveCustomerPaymentTerm(request.getCustomerPaymentTerm()));
            String paymentTermCode = invoice.getCustomerPaymentTerm() == null
                    ? null
                    : invoice.getCustomerPaymentTerm().getId().getCode();
            if (requiresPaymentTermApproval(paymentTermCode)) {
                boolean wasPendingApproval = UrgentRequestStatus.PENDING_APPROVAL.equals(invoice.getRequiredApproveStatus());
                invoice.setStatus(InvoiceStatus.DRAFT);
                invoice.setRequiredApprove(Boolean.TRUE);
                invoice.setRequiredApproveReason("ลูกค้าขอเปลี่ยนเงื่อนไขการชำระเงิน");
                invoice.setRequiredApproveStatus(UrgentRequestStatus.PENDING_APPROVAL);
                invoice.setRequestRequiredApprovedBy(user.getId());
                invoice.setRequestRequiredApprovedDate(now);
                invoice.setApprovedBy(null);
                invoice.setApprovedDate(null);
                invoice.setRejectedBy(null);
                invoice.setRejectedDate(null);
                invoice.setRejectReason(null);
                shouldCreateRequiredApproveRequest = !wasPendingApproval;
            } else {
                invoice.setStatus(InvoiceStatus.ISSUED);
            }
        }
        if (request.getCustomerSnapshot() != null) {
            applyCustomerSnapshot(invoice, null, request.getCustomerSnapshot());
        }
        if (request.getRemark() != null) {
            invoice.setRemark(StringUtils.trimToNull(request.getRemark()));
        }
        if (request.getCustomerPurchaseOrderNo() != null) {
            invoice.setCustomerPurchaseOrderNo(StringUtils.trimToNull(request.getCustomerPurchaseOrderNo()));
        }
        if (request.getItems() != null) {
            Map<Long, UpdateInvoiceRequest.Item> requestedItems = new HashMap<>();
            for (UpdateInvoiceRequest.Item itemRequest : request.getItems()) {
                if (itemRequest == null || itemRequest.getId() == null
                        || itemRequest.getUnitPrice() == null || itemRequest.getQuantity() == null) {
                    throw new InvalidRequestException("Each invoice item requires id, unitPrice and quantity.");
                }
                if (itemRequest.getUnitPrice().signum() < 0 || itemRequest.getQuantity().signum() <= 0) {
                    throw new InvalidRequestException("Invoice item unitPrice must be non-negative and quantity must be greater than zero.");
                }
                if (requestedItems.put(itemRequest.getId(), itemRequest) != null) {
                    throw new InvalidRequestException("Duplicate invoice item id " + itemRequest.getId());
                }
            }

            BigDecimal subTotal = BigDecimal.ZERO;
            for (InvoiceDetailEntity item : invoice.getItems()) {
                UpdateInvoiceRequest.Item itemRequest = requestedItems.remove(item.getId());
                if (itemRequest != null) {
                    item.setUnitPrice(itemRequest.getUnitPrice());
                    item.setQuantity(itemRequest.getQuantity());
                }
                BigDecimal lineAmount = defaultIfNull(item.getUnitPrice())
                        .multiply(defaultIfNull(item.getQuantity()))
                        .setScale(2, RoundingMode.HALF_UP);
                item.setAmount(lineAmount);
                subTotal = subTotal.add(lineAmount);
            }
            if (!requestedItems.isEmpty()) {
                throw new InvalidRequestException("One or more invoice item ids do not belong to this invoice.");
            }

            subTotal = subTotal.setScale(2, RoundingMode.HALF_UP);
            BigDecimal discount = defaultIfNull(invoice.getDiscount());
            BigDecimal taxableAmount = subTotal.subtract(discount).max(BigDecimal.ZERO);
            BigDecimal vat = taxableAmount.multiply(defaultIfNull(invoice.getVatRate()))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal freight = defaultIfNull(invoice.getFreight());
            BigDecimal grandTotal = taxableAmount.add(vat).add(freight).setScale(2, RoundingMode.HALF_UP);
            BigDecimal paidTotal = defaultIfNull(invoice.getPaidTotal());
            if (paidTotal.compareTo(grandTotal) > 0) {
                throw new InvalidRequestException("Invoice total cannot be less than the amount already paid.");
            }
            invoice.setSubTotal(subTotal);
            invoice.setAmount(subTotal.subtract(freight).setScale(2, RoundingMode.HALF_UP));
            invoice.setVat(vat);
            invoice.setGrandTotal(grandTotal);
            invoice.setOutstandingTotal(grandTotal.subtract(paidTotal).setScale(2, RoundingMode.HALF_UP));
        }
        invoice.setRevNo(defaultRevNo(invoice.getRevNo()) + 1);
        invoice.setUpdatedBy(user);
        invoice.setUpdatedDate(now);

        InvoiceEntity saved = invoiceRepository.save(invoice);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        salesPerformanceService.refreshForSalesOrder(saved.getSalesOrder());
        customerAnnualSalesService.refreshForSalesOrder(saved.getSalesOrder());
        if (shouldCreateRequiredApproveRequest) {
            try {
                approvalService.createInvoicePaymentTermApprovalRequest(saved, userId);
            } catch (Exception exception) {
                throw new InvalidRequestException("Cannot create invoice approval request: " + exception.getMessage());
            }
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("deliveryDate", beforeDeliveryDate);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("deliveryDate", nextDeliveryDate);
        detail.put("before", before);
        detail.put("after", after);

        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                saved.getInvoiceNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.API,
                "อัปเดต Invoice เลขที่ " + saved.getInvoiceNo(),
                detail
        );

        return mapToDto(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto cancelInvoice(String invoiceNo, InvoiceStatusChangeRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        return changeInvoiceStatus(invoiceNo, request, userId, InvoiceStatus.CANCELLED);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto voidInvoice(String invoiceNo, InvoiceStatusChangeRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        return changeInvoiceStatus(invoiceNo, request, userId, InvoiceStatus.VOID);
    }

    private InvoiceDto changeInvoiceStatus(String invoiceNo, InvoiceStatusChangeRequest request, String userId,
                                           InvoiceStatus nextStatus)
            throws DataNotFoundException, InvalidRequestException {
        if (request == null || StringUtils.isBlank(request.getReason())) {
            throw new InvalidRequestException("reason is required");
        }
        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        if (invoice.getStatus() == InvoiceStatus.CANCELLED || invoice.getStatus() == InvoiceStatus.VOID) {
            throw new InvalidRequestException("Invoice is already cancelled or void");
        }
        boolean hasActiveReceipt = receiptRepository.findByInvoiceInvoiceNoOrderByCreatedDateDesc(invoiceNo).stream()
                .anyMatch(receipt -> receipt.getStatus() != ReceiptStatus.CANCELLED
                        && receipt.getStatus() != ReceiptStatus.VOID);
        if (hasActiveReceipt) {
            throw new InvalidRequestException("Invoice with an active receipt cannot be changed");
        }
        boolean hasApprovedPayment = invoice.getPayments().stream()
                .anyMatch(payment -> payment.getStatus() == InvoicePaymentStatus.APPROVE);
        if (nextStatus == InvoiceStatus.CANCELLED && hasApprovedPayment) {
            throw new InvalidRequestException("Invoice with approved payment must be voided instead");
        }
        if (nextStatus == InvoiceStatus.CANCELLED
                && !EnumSet.of(InvoiceStatus.DRAFT, InvoiceStatus.ISSUED, InvoiceStatus.AWAITING_VALIDATION)
                .contains(invoice.getStatus())) {
            throw new InvalidRequestException("Invoice status cannot be cancelled");
        }
        if (nextStatus == InvoiceStatus.VOID
                && !EnumSet.of(InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.PAID)
                .contains(invoice.getStatus())) {
            throw new InvalidRequestException("Invoice status cannot be voided");
        }
        InvoiceStatus previousStatus = invoice.getStatus();
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        if (nextStatus == InvoiceStatus.CANCELLED) {
            invoice.getPayments().stream()
                    .filter(payment -> payment.getStatus() == InvoicePaymentStatus.PENDING)
                    .forEach(payment -> {
                        payment.setStatus(InvoicePaymentStatus.REJECT);
                        updateAllocationStatuses(payment, "REJECTED");
                        payment.setUpdatedBy(user);
                        payment.setUpdatedDate(now);
                    });
            invoice.setPaidTotal(BigDecimal.ZERO);
            invoice.setOutstandingTotal(defaultIfNull(invoice.getGrandTotal()));
        }
        if (nextStatus == InvoiceStatus.VOID) {
            invoice.getPayments().stream()
                    .filter(payment -> payment.getStatus() != InvoicePaymentStatus.VOID)
                    .forEach(payment -> {
                        payment.setStatus(InvoicePaymentStatus.VOID);
                        payment.setUpdatedBy(user);
                        payment.setUpdatedDate(now);
                    });
        }
        invoice.setStatus(nextStatus);
        invoice.setStatusReason(request.getReason().trim());
        invoice.setStatusChangedBy(userId);
        invoice.setStatusChangedDate(now);
        invoice.setUpdatedBy(user);
        invoice.setUpdatedDate(now);
        InvoiceEntity saved = invoiceRepository.saveAndFlush(invoice);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        salesOrderService.recalculatePaymentSummary(saved.getSalesOrder().getSalesOrderNo());
        salesPerformanceService.refreshForSalesOrder(saved.getSalesOrder());
        customerAnnualSalesService.refreshForSalesOrder(saved.getSalesOrder());
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("previousStatus", previousStatus);
        detail.put("status", nextStatus);
        detail.put("reason", request.getReason().trim());
        activityHistoryService.record(ActivityEntityType.INVOICE, invoiceNo, userId,
                ActivityActorType.USER, ActivityAction.STATUS_CHANGE, ActivitySource.API,
                (nextStatus == InvoiceStatus.VOID ? "Void" : "ยกเลิก") + " Invoice เลขที่ " + invoiceNo, detail);
        return mapToDto(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto approveRequiredApprove(String invoiceNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        validateRequiredApproveSuperAdmin(userId);
        validateRequiredApprovePending(invoiceNo);
        approvalService.approveLatestApprovalByEntity(ActivityEntityType.INVOICE, invoiceNo, userId);
        return getInvoiceById(invoiceNo);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto rejectRequiredApprove(
            String invoiceNo, RejectInvoiceRequiredApproveRequest request, String userId
    ) throws DataNotFoundException, InvalidRequestException {
        validateRequiredApproveSuperAdmin(userId);
        if (request == null || StringUtils.isBlank(request.getReason())) {
            throw new InvalidRequestException("reason is required.");
        }
        validateRequiredApprovePending(invoiceNo);
        approvalService.rejectLatestApprovalByEntity(ActivityEntityType.INVOICE, invoiceNo, request.getReason().trim(), userId);
        return getInvoiceById(invoiceNo);
    }

    @Transactional(readOnly = true)
    public InvoiceAwaitingValidationResponse resolveAwaitingValidationToken(String token) throws DataNotFoundException, InvalidRequestException {
        AwaitingValidationTokenClaims claims = parseAwaitingValidationToken(token);
        InvoiceEntity entity = invoiceRepository.findById(claims.invoiceNo())
                .orElseThrow(() -> new DataNotFoundException("Invoice " + claims.invoiceNo() + " not found."));
        resolvePayment(entity, claims.paymentId());
        return InvoiceAwaitingValidationResponse.builder()
                .invoice(mapToDto(entity))
                .paymentId(claims.paymentId())
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceAwaitingValidationResponse approveAwaitingValidationByToken(String token)
            throws DataNotFoundException, InvalidRequestException {
        AwaitingValidationTokenClaims claims = parseAwaitingValidationToken(token);
        InvoiceEntity invoice = invoiceRepository.findById(claims.invoiceNo())
                .orElseThrow(() -> new DataNotFoundException("Invoice " + claims.invoiceNo() + " not found."));
        InvoicePaymentEntity payment = resolvePayment(invoice, claims.paymentId());

        if (payment.getStatus() != InvoicePaymentStatus.PENDING) {
            throw new InvalidRequestException("Invoice payment is already processed.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        payment.setStatus(InvoicePaymentStatus.APPROVE);
        updateAllocationStatuses(payment, "APPROVED");
        payment.setUpdatedBy(null);
        payment.setUpdatedDate(now);
        invoice.setStatus(resolveValidatedInvoiceStatus(invoice));
        invoice.setUpdatedBy(null);
        invoice.setUpdatedDate(now);

        // Persist the approved payment and final invoice status first. The
        // procurement status transition must only happen after validation.
        InvoiceEntity saved = invoiceRepository.saveAndFlush(invoice);
        markSalesOrderReadyForProcurementIfFirstInstallmentPaid(saved, PUBLIC_TOKEN_ACTOR);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        salesOrderService.recalculatePaymentSummary(saved.getSalesOrder().getSalesOrderNo());
        salesPerformanceService.refreshForSalesOrder(saved.getSalesOrder());
        customerAnnualSalesService.refreshForSalesOrder(saved.getSalesOrder());
        recordAwaitingValidationDecisionActivity(
                saved,
                payment,
                ActivityAction.APPROVE,
                "อนุมัติการรับชำระเงินผ่านลิงก์สาธารณะ"
        );
        return InvoiceAwaitingValidationResponse.builder()
                .invoice(mapToDto(saved))
                .paymentId(payment.getId())
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceAwaitingValidationResponse rejectAwaitingValidationByToken(String token)
            throws DataNotFoundException, InvalidRequestException {
        AwaitingValidationTokenClaims claims = parseAwaitingValidationToken(token);
        InvoiceEntity invoice = invoiceRepository.findById(claims.invoiceNo())
                .orElseThrow(() -> new DataNotFoundException("Invoice " + claims.invoiceNo() + " not found."));
        InvoicePaymentEntity payment = resolvePayment(invoice, claims.paymentId());

        if (payment.getStatus() != InvoicePaymentStatus.PENDING) {
            throw new InvalidRequestException("Invoice payment is already processed.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        BigDecimal nextPaidTotal = defaultIfNull(invoice.getPaidTotal()).subtract(defaultIfNull(payment.getAmount()));
        if (nextPaidTotal.compareTo(BigDecimal.ZERO) < 0) {
            nextPaidTotal = BigDecimal.ZERO;
        }

        BigDecimal nextOutstandingTotal = defaultIfNull(invoice.getGrandTotal()).subtract(nextPaidTotal);
        if (nextOutstandingTotal.compareTo(BigDecimal.ZERO) < 0) {
            nextOutstandingTotal = BigDecimal.ZERO;
        }

        payment.setStatus(InvoicePaymentStatus.REJECT);
        updateAllocationStatuses(payment, "REJECTED");
        payment.setUpdatedBy(null);
        payment.setUpdatedDate(now);
        invoice.setPaidTotal(nextPaidTotal);
        invoice.setOutstandingTotal(nextOutstandingTotal);
        invoice.setStatus(resolveValidatedInvoiceStatus(invoice));
        invoice.setUpdatedBy(null);
        invoice.setUpdatedDate(now);

        InvoiceEntity saved = invoiceRepository.save(invoice);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        salesOrderService.recalculatePaymentSummary(saved.getSalesOrder().getSalesOrderNo());
        salesPerformanceService.refreshForSalesOrder(saved.getSalesOrder());
        customerAnnualSalesService.refreshForSalesOrder(saved.getSalesOrder());
        recordAwaitingValidationDecisionActivity(
                saved,
                payment,
                ActivityAction.REJECT,
                "ปฏิเสธการรับชำระเงินผ่านลิงก์สาธารณะ"
        );
        return InvoiceAwaitingValidationResponse.builder()
                .invoice(mapToDto(saved))
                .paymentId(payment.getId())
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto approveAwaitingValidation(String invoiceNo, Long paymentId, String userId)
            throws DataNotFoundException, InvalidRequestException {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        InvoicePaymentEntity payment = resolvePayment(invoice, paymentId);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED || invoice.getStatus() == InvoiceStatus.VOID) {
            throw new InvalidRequestException("Invoice is no longer active.");
        }
        if (payment.getStatus() != InvoicePaymentStatus.PENDING) {
            throw new InvalidRequestException("Invoice payment is already processed.");
        }
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        payment.setStatus(InvoicePaymentStatus.APPROVE);
        updateAllocationStatuses(payment, "APPROVED");
        payment.setUpdatedBy(userRepository.findById(userId).orElse(null));
        payment.setUpdatedDate(now);
        invoice.setStatus(resolveValidatedInvoiceStatus(invoice));
        invoice.setUpdatedBy(userRepository.findById(userId).orElse(null));
        invoice.setUpdatedDate(now);
        InvoiceEntity saved = invoiceRepository.saveAndFlush(invoice);
        markSalesOrderReadyForProcurementIfFirstInstallmentPaid(saved, userId);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        salesOrderService.recalculatePaymentSummary(saved.getSalesOrder().getSalesOrderNo());
        salesPerformanceService.refreshForSalesOrder(saved.getSalesOrder());
        customerAnnualSalesService.refreshForSalesOrder(saved.getSalesOrder());
        recordAwaitingValidationDecisionActivity(saved, payment, ActivityAction.APPROVE,
                "อนุมัติการรับชำระเงินในระบบ");
        return mapToDto(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto rejectAwaitingValidation(String invoiceNo, Long paymentId, String reason, String userId)
            throws DataNotFoundException, InvalidRequestException {
        if (StringUtils.isBlank(reason)) {
            throw new InvalidRequestException("reason is required.");
        }
        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        InvoicePaymentEntity payment = resolvePayment(invoice, paymentId);
        if (payment.getStatus() != InvoicePaymentStatus.PENDING) {
            throw new InvalidRequestException("Invoice payment is already processed.");
        }
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        BigDecimal nextPaidTotal = defaultIfNull(invoice.getPaidTotal()).subtract(defaultIfNull(payment.getAmount()));
        if (nextPaidTotal.compareTo(BigDecimal.ZERO) < 0) nextPaidTotal = BigDecimal.ZERO;
        BigDecimal nextOutstandingTotal = defaultIfNull(invoice.getGrandTotal()).subtract(nextPaidTotal);
        if (nextOutstandingTotal.compareTo(BigDecimal.ZERO) < 0) nextOutstandingTotal = BigDecimal.ZERO;
        payment.setStatus(InvoicePaymentStatus.REJECT);
        updateAllocationStatuses(payment, "REJECTED");
        payment.setUpdatedBy(userRepository.findById(userId).orElse(null));
        payment.setUpdatedDate(now);
        invoice.setPaidTotal(nextPaidTotal);
        invoice.setOutstandingTotal(nextOutstandingTotal);
        invoice.setStatus(resolveValidatedInvoiceStatus(invoice));
        invoice.setUpdatedBy(userRepository.findById(userId).orElse(null));
        invoice.setUpdatedDate(now);
        InvoiceEntity saved = invoiceRepository.save(invoice);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        salesOrderService.recalculatePaymentSummary(saved.getSalesOrder().getSalesOrderNo());
        salesPerformanceService.refreshForSalesOrder(saved.getSalesOrder());
        customerAnnualSalesService.refreshForSalesOrder(saved.getSalesOrder());
        recordAwaitingValidationDecisionActivity(saved, payment, ActivityAction.REJECT,
                "ปฏิเสธการรับชำระเงินในระบบ: " + reason.trim());
        return mapToDto(saved);
    }

    @Transactional(readOnly = true)
    public List<InvoicePendingPaymentDto> getPendingInvoicePayments() {
        return invoicePaymentRepository.findByStatusOrderByCreatedDateAsc(InvoicePaymentStatus.PENDING)
                .stream()
                .map(payment -> {
                    InvoiceEntity invoice = payment.getInvoice();
                    InvoicePendingPaymentDto dto = new InvoicePendingPaymentDto();
                    dto.setPaymentId(payment.getId());
                    dto.setInvoiceNo(invoice.getInvoiceNo());
                    dto.setSalesOrderNo(invoice.getSalesOrder() == null ? null : invoice.getSalesOrder().getSalesOrderNo());
                    dto.setCustomerId(invoice.getCustomer() == null ? null : invoice.getCustomer().getId());
                    dto.setCustomerName(invoice.getCustomerNameSnapshot() != null
                            ? invoice.getCustomerNameSnapshot()
                            : invoice.getCustomer() == null ? null : invoice.getCustomer().getCustomerName());
                    dto.setAmount(payment.getAmount());
                    dto.setReceivedAmount(payment.getReceivedAmount());
                    dto.setUnallocatedAmount(payment.getUnallocatedAmount());
                    dto.setPaymentMethod(payment.getPaymentMethod());
                    dto.setPaymentDate(payment.getPaymentDate());
                    dto.setCreatedDate(payment.getCreatedDate());
                    dto.setStatus(payment.getStatus());
                    dto.setSlipFileName(payment.getSlipFileName());
                    dto.setSlipFileUrl(payment.getSlipFileUrl());
                    return dto;
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public List<InvoiceDto> getInvoicesBySalesOrderId(String salesOrderId) {
        return invoiceRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderId)
                .stream()
                .map(this::mapToDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public Pageable<InvoiceDto> searchInvoices(SearchInvoiceRequest request, PageableRequest pageableRequest) {
        SearchInvoiceRequest criteria = Optional.ofNullable(request).orElseGet(SearchInvoiceRequest::new);
        if (pageableRequest.getSortBy() == null || pageableRequest.getSortDirection() == null) {
            pageableRequest.setSortBy("docDate");
            pageableRequest.setSortDirection(Sort.Direction.DESC);
        }

        Page<InvoiceDto> page = invoiceRepository
                .findAll(buildSearchCriteria(criteria), pageableRequest.build())
                .map(this::mapToDto);

        Pageable<InvoiceDto> response = new Pageable<>();
        response.setRecords(page.getContent());
        response.setPagination(Pagination.build(page));
        return response;
    }

    private Specification<InvoiceEntity> buildSearchCriteria(SearchInvoiceRequest request) {
        return Specification.<InvoiceEntity>where(null)
                .and(invoiceNoEqual(request.getInvoiceNo()))
                .and(customerIdEqual(request.getCustomerId()))
                .and(salesIdEqual(request.getSalesId()))
                .and(statusEqual(request.getStatus()))
                .and(statusIn(request.getStatuses()))
                .and(docDateBetween(request.getDocDateStart(), request.getDocDateEnd()))
                .and(keywordContains(request.getKeyword()));
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto receivePayment(
            String invoiceNo,
            ZonedDateTime paymentDate,
            BigDecimal amount,
            PaymentMethod paymentMethod,
            String chequeBank,
            String chequeNo,
            LocalDate chequeDate,
            String chequeBranch,
            MultipartFile[] slipFiles,
            MultipartFile slipFile,
            String userId
    ) throws Exception {
        if (paymentDate == null) {
            throw new InvalidRequestException("paymentDate is required");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidRequestException("amount must be greater than zero");
        }
        if (paymentMethod == null) {
            throw new InvalidRequestException("paymentMethod is required");
        }
        List<MultipartFile> uploadFiles = resolveSlipFiles(slipFiles, slipFile);
        if (paymentMethod == PaymentMethod.TRANSFER && uploadFiles.isEmpty()) {
            throw new InvalidRequestException("slipFiles is required for transfer payment");
        }
        if (paymentMethod == PaymentMethod.CHEQUE) {
            if (StringUtils.isBlank(chequeBank)) {
                throw new InvalidRequestException("chequeBank is required for cheque payment");
            }
            if (StringUtils.isBlank(chequeNo)) {
                throw new InvalidRequestException("chequeNo is required for cheque payment");
            }
            if (chequeDate == null) {
                throw new InvalidRequestException("chequeDate is required for cheque payment");
            }
        }

        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        BigDecimal currentOutstanding = defaultIfNull(invoice.getOutstandingTotal());
        if (currentOutstanding.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidRequestException("Invoice has no outstanding balance");
        }
        BigDecimal appliedAmount = amount.min(currentOutstanding);
        BigDecimal unallocatedAmount = amount.subtract(appliedAmount).setScale(5, RoundingMode.HALF_UP);

        BigDecimal beforePaidTotal = defaultIfNull(invoice.getPaidTotal());
        BigDecimal beforeOutstandingTotal = currentOutstanding;
        InvoiceStatus beforeStatus = invoice.getStatus();

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        InvoicePaymentEntity payment = new InvoicePaymentEntity();
        payment.setPaymentDate(paymentDate);
        // Keep amount as the amount applied to this invoice for backward compatibility.
        payment.setAmount(appliedAmount);
        payment.setReceivedAmount(amount);
        payment.setUnallocatedAmount(unallocatedAmount);
        payment.setPaymentMethod(paymentMethod);
        payment.setChequeBank(StringUtils.trimToNull(chequeBank));
        payment.setChequeNo(StringUtils.trimToNull(chequeNo));
        payment.setChequeDate(chequeDate);
        payment.setChequeBranch(StringUtils.trimToNull(chequeBranch));
        payment.setStatus(InvoicePaymentStatus.PENDING);
        payment.setCreatedBy(user);
        payment.setUpdatedBy(user);
        payment.setCreatedDate(now);
        payment.setUpdatedDate(now);

        List<InvoicePaymentAttachmentEntity> attachments = new ArrayList<>();
        for (int index = 0; index < uploadFiles.size(); index++) {
            MultipartFile file = uploadFiles.get(index);
            if (file == null || file.isEmpty()) {
                continue;
            }

            UploadFileResponse uploadedSlip = fileStorageService.uploadFile(file);
            InvoicePaymentAttachmentEntity attachment = new InvoicePaymentAttachmentEntity();
            attachment.setFileName(uploadedSlip.getFileName());
            attachment.setOriginalFileName(file.getOriginalFilename());
            attachment.setFileUrl(uploadedSlip.getUrl());
            attachment.setContentType(uploadedSlip.getContentType());
            attachment.setFileSize(file.getSize());
            attachment.setSortOrder(index);
            payment.addSlipFile(attachment);
            attachments.add(attachment);
        }

        if (!attachments.isEmpty()) {
            InvoicePaymentAttachmentEntity firstAttachment = attachments.get(0);
            payment.setSlipFileName(firstAttachment.getFileName());
            payment.setSlipFileUrl(firstAttachment.getFileUrl());
        }

        BigDecimal nextPaidTotal = beforePaidTotal.add(appliedAmount);
        BigDecimal nextOutstandingTotal = defaultIfNull(invoice.getGrandTotal()).subtract(nextPaidTotal);
        if (nextOutstandingTotal.compareTo(BigDecimal.ZERO) < 0) {
            nextOutstandingTotal = BigDecimal.ZERO;
        }

        invoice.setPaidTotal(nextPaidTotal);
        invoice.setOutstandingTotal(nextOutstandingTotal);
        invoice.setStatus(InvoiceStatus.AWAITING_VALIDATION);
        invoice.setUpdatedBy(user);
        invoice.setUpdatedDate(now);

        InvoicePaymentAllocationEntity invoiceAllocation = new InvoicePaymentAllocationEntity();
        invoiceAllocation.setCustomer(invoice.getCustomer());
        invoiceAllocation.setInvoice(invoice);
        invoiceAllocation.setSalesOrder(invoice.getSalesOrder());
        invoiceAllocation.setPaymentSchedule(invoice.getPaymentSchedule());
        invoiceAllocation.setAllocationType("INVOICE");
        invoiceAllocation.setAllocatedAmount(appliedAmount);
        invoiceAllocation.setStatus("PENDING");
        invoiceAllocation.setCreatedDate(now);
        invoiceAllocation.setUpdatedDate(now);
        payment.addAllocation(invoiceAllocation);

        if (unallocatedAmount.compareTo(BigDecimal.ZERO) > 0) {
            InvoicePaymentAllocationEntity advanceAllocation = new InvoicePaymentAllocationEntity();
            advanceAllocation.setCustomer(invoice.getCustomer());
            advanceAllocation.setSalesOrder(invoice.getSalesOrder());
            advanceAllocation.setAllocationType("ADVANCE");
            advanceAllocation.setAllocatedAmount(unallocatedAmount);
            advanceAllocation.setStatus("PENDING");
            advanceAllocation.setCreatedDate(now);
            advanceAllocation.setUpdatedDate(now);
            payment.addAllocation(advanceAllocation);
        }

        invoice.addPayment(payment);
        InvoiceEntity saved = invoiceRepository.saveAndFlush(invoice);
        salesOrderPaymentScheduleService.recalculateStatuses(saved.getSalesOrder().getSalesOrderNo());
        recordReceivePaymentActivity(saved, payment, beforePaidTotal, beforeOutstandingTotal, beforeStatus, userId);
//        sendAwaitingValidationNotifications(saved, savedPayment);
        return mapToDto(saved);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto addPaymentAttachments(
            String invoiceNo,
            Long paymentId,
            List<MultipartFile> files,
            String userId
    ) throws Exception {
        if (files == null || files.stream().noneMatch(file -> file != null && !file.isEmpty())) {
            throw new InvalidRequestException("Attachments are required");
        }

        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        InvoicePaymentEntity payment = invoice.getPayments().stream()
                .filter(item -> Objects.equals(item.getId(), paymentId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Invoice payment " + paymentId + " not found."));

        int sortOrder = payment.getSlipFiles().stream()
                .map(InvoicePaymentAttachmentEntity::getSortOrder)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(-1) + 1;
        List<Map<String, Object>> uploadedFiles = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) continue;
            UploadFileResponse uploaded = fileStorageService.uploadFile(file);
            InvoicePaymentAttachmentEntity attachment = new InvoicePaymentAttachmentEntity();
            attachment.setFileName(uploaded.getFileName());
            attachment.setOriginalFileName(file.getOriginalFilename());
            attachment.setFileUrl(uploaded.getUrl());
            attachment.setContentType(uploaded.getContentType());
            attachment.setFileSize(file.getSize());
            attachment.setSortOrder(sortOrder++);
            attachment.setCreatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
            attachment.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
            payment.addSlipFile(attachment);
            uploadedFiles.add(Map.of(
                    "fileName", StringUtils.defaultString(attachment.getFileName()),
                    "originalFileName", StringUtils.defaultString(attachment.getOriginalFileName()),
                    "fileUrl", StringUtils.defaultString(attachment.getFileUrl())
            ));
        }
        syncLegacySlipFields(payment);
        payment.setUpdatedBy(user);
        payment.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        invoiceRepository.saveAndFlush(invoice);
        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                invoice.getInvoiceNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "เพิ่มไฟล์แนบการรับชำระเงิน Invoice เลขที่ " + invoice.getInvoiceNo(),
                Map.of(
                        "paymentId", payment.getId(),
                        "attachmentCount", uploadedFiles.size(),
                        "attachments", uploadedFiles
                )
        );
        return mapToDto(invoice);
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto deletePaymentAttachment(
            String invoiceNo,
            Long paymentId,
            Long attachmentId,
            String userId
    ) throws DataNotFoundException {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        InvoicePaymentEntity payment = invoice.getPayments().stream()
                .filter(item -> Objects.equals(item.getId(), paymentId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Invoice payment " + paymentId + " not found."));
        InvoicePaymentAttachmentEntity attachment = invoicePaymentAttachmentRepository
                .findByIdAndInvoicePaymentId(attachmentId, paymentId)
                .orElseThrow(() -> new DataNotFoundException("Invoice payment attachment " + attachmentId + " not found."));

        Map<String, Object> attachmentDetail = new LinkedHashMap<>();
        attachmentDetail.put("paymentId", paymentId);
        attachmentDetail.put("attachmentId", attachment.getId());
        attachmentDetail.put("fileName", attachment.getFileName());
        attachmentDetail.put("originalFileName", attachment.getOriginalFileName());
        attachmentDetail.put("fileUrl", attachment.getFileUrl());

        payment.getSlipFiles().remove(attachment);
        syncLegacySlipFields(payment);
        payment.setUpdatedBy(user);
        payment.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        invoiceRepository.saveAndFlush(invoice);
        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                invoice.getInvoiceNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "ลบไฟล์แนบการรับชำระเงิน Invoice เลขที่ " + invoice.getInvoiceNo(),
                attachmentDetail
        );
        return mapToDto(invoice);
    }

    private void syncLegacySlipFields(InvoicePaymentEntity payment) {
        InvoicePaymentAttachmentEntity first = payment.getSlipFiles().stream().findFirst().orElse(null);
        payment.setSlipFileName(first == null ? null : first.getFileName());
        payment.setSlipFileUrl(first == null ? null : first.getFileUrl());
    }

    @Transactional(rollbackFor = Exception.class)
    public InvoiceDto sendAwaitingValidationNotification(String invoiceNo, Long paymentId, String userId) throws Exception {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        InvoicePaymentEntity payment = invoice.getPayments().stream()
                .filter(item -> Objects.equals(item.getId(), paymentId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Invoice payment " + paymentId + " not found."));

        if (invoice.getStatus() != InvoiceStatus.AWAITING_VALIDATION) {
            throw new InvalidRequestException("Invoice status must be AWAITING_VALIDATION.");
        }

        sendAwaitingValidationNotifications(invoice, payment);

        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                invoice.getInvoiceNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "ส่งแจ้งเตือนตรวจสอบการรับชำระเงิน Invoice เลขที่ " + invoice.getInvoiceNo(),
                Map.of(
                        "paymentId", payment.getId(),
                        "paymentAmount", payment.getAmount(),
                        "paymentMethod", payment.getPaymentMethod()
                )
        );

        return mapToDto(invoice);
    }

    @Transactional(readOnly = true)
    public DownloadDocumentDto getInvoiceDocumentById(String invoiceNo, DocumentRequest documentRequest) throws Exception {
        log.info("Get invoice document by {}", invoiceNo);

        InvoiceEntity invoiceEntity = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        String fileName = invoiceEntity.getInvoiceNo();

        if (documentRequest.getFormat().equals(ExportFileFormat.PDF)) {
            List<byte[]> pdfBytesList = new ArrayList<>();

            if (documentRequest.getIsOriginal()) {
                pdfBytesList.add((byte[]) reportService.getInvoiceDocument(
                        buildInvoiceDocumentDto(invoiceEntity, Boolean.FALSE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                ));
            }
            if (documentRequest.getIsCopy()) {
                pdfBytesList.add((byte[]) reportService.getInvoiceDocument(
                        buildInvoiceDocumentDto(invoiceEntity, Boolean.TRUE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                ));
            }

            byte[] mergedPdf = PdfMergeUtil.merge(pdfBytesList);
            return new DownloadDocumentDto(fileName, documentRequest.getFormat(), List.of(new DownloadDocumentDto.FileItem(fileName + "." + documentRequest.getFormat(), Base64.getEncoder().encodeToString(mergedPdf) , "application/pdf")));
        } else if (documentRequest.getFormat().equals(ExportFileFormat.JPG)) {
            List<byte[]> pages = new ArrayList<>();

            if (documentRequest.getIsOriginal()) {
                List<byte[]> originalPages = (List<byte[]>) reportService.getInvoiceDocument(
                        buildInvoiceDocumentDto(invoiceEntity, Boolean.FALSE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                );
                pages.addAll(originalPages);
            }
            if (documentRequest.getIsCopy()) {
                List<byte[]> copyPages = (List<byte[]>) reportService.getInvoiceDocument(
                        buildInvoiceDocumentDto(invoiceEntity, Boolean.TRUE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                );
                pages.addAll(copyPages);
            }
            List<DownloadDocumentDto.FileItem> files = new ArrayList<>();
            for (int i = 0; i< pages.size(); i++) {
                String pageFileName = fileName + "_page_" + 1 + "." + documentRequest.getFormat();
                files.add(new DownloadDocumentDto.FileItem(pageFileName, Base64.getEncoder().encodeToString(pages.get(i)), "image/jpeg"));
            }
            return new DownloadDocumentDto(fileName, documentRequest.getFormat(), files);
        }

        return null;
    }

    private void validateCreateRequest(CreateInvoiceRequest request) throws InvalidRequestException {
        if (request == null) {
            throw new InvalidRequestException("Request is required");
        }
        if (StringUtils.isBlank(request.getSalesOrderNo())) {
            throw new InvalidRequestException("salesOrderNo is required");
        }
    }

    private Integer resolveInstallmentNo(SalesOrderEntity salesOrder, CreateInvoiceRequest request)
            throws InvalidRequestException {
        Integer installmentNo = request.getInstallmentNo();
        if (installmentNo == null) {
            long previousInvoices = invoiceRepository
                    .findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrder.getSalesOrderNo()).stream()
                    .filter(invoice -> invoice.getStatus() == InvoiceStatus.ISSUED
                            || invoice.getStatus() == InvoiceStatus.AWAITING_VALIDATION
                            || invoice.getStatus() == InvoiceStatus.PARTIALLY_PAID
                            || invoice.getStatus() == InvoiceStatus.PAID)
                    .count();
            installmentNo = Math.toIntExact(previousInvoices + 1);
        }
        if (installmentNo < 1) throw new InvalidRequestException("installmentNo must be greater than zero.");
        return installmentNo;
    }

    private Integer resolveInstallmentCount(SalesOrderEntity salesOrder, CreateInvoiceRequest request)
            throws InvalidRequestException {
        Integer count = request.getInstallmentCount();
        if (count == null) {
            String term = StringUtils.defaultIfBlank(request.getCustomerPaymentTerm(),
                    salesOrder.getCustomer() != null && salesOrder.getCustomer().getCustomerPaymentTerm() != null
                            ? salesOrder.getCustomer().getCustomerPaymentTerm().getId().getCode() : null);
            count = "DEP35_35_30_BBS".equals(term) ? 3 : 2;
        }
        if (count < 1 || count > 10) throw new InvalidRequestException("installmentCount must be between 1 and 10.");
        Integer installmentNo = resolveInstallmentNo(salesOrder, request);
        if (installmentNo > count) {
            throw new InvalidRequestException("installmentNo cannot exceed installmentCount.");
        }
        return count;
    }

    private boolean requiresPaymentTermApproval(String paymentTerm) {
        return Set.of("DEP30_BBS", "AFS100", "DEP35_35_30_BBS").contains(StringUtils.trimToEmpty(paymentTerm));
    }

    private void validateRequiredApproveSuperAdmin(String userId) throws InvalidRequestException {
        if (!StringUtils.equals("SUPER_ADMIN", userProfileService.getRoleCodeFromId(userId))) {
            throw new InvalidRequestException("Only SUPER_ADMIN can approve or reject invoice.");
        }
    }

    private void validateRequiredApprovePending(String invoiceNo)
            throws DataNotFoundException, InvalidRequestException {
        InvoiceEntity invoice = invoiceRepository.findById(invoiceNo)
                .orElseThrow(() -> new DataNotFoundException("Invoice " + invoiceNo + " not found."));
        if (!Boolean.TRUE.equals(invoice.getRequiredApprove())
                || !UrgentRequestStatus.PENDING_APPROVAL.equals(invoice.getRequiredApproveStatus())) {
            throw new InvalidRequestException("Invoice is not pending approval.");
        }
    }

    private SystemConfigEntity resolveCustomerPaymentTerm(String paymentTerm) throws DataNotFoundException {
        String code = StringUtils.trimToNull(paymentTerm);
        if (code == null) {
            return null;
        }
        return systemConfigRepository.findByIdGroupCodeAndIdCode(SystemConstant.CUSTOMER_PAYMENT_TERM, code)
                .orElseThrow(() -> new DataNotFoundException("Customer payment term " + code + " not found."));
    }

    private String generateInvoiceNo() {
        return generatedIdSequenceService.getNextIdWithMonth(INVOICE_PREFIX, 4);
    }

    private String resolveQuotationNo(String salesOrderNo) {
        return requestPriceHeaderRepository.findFirstBySaleOrderId(salesOrderNo)
                .map(RfqHeaderEntity::getQuotationNo)
                .orElse(null);
    }

    private String buildCustomerAddressSnapshot(CustomerAddressEntity address) {
        if (address == null) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        appendSnapshot(builder, address.getAddressLine1());
        appendSnapshot(builder, address.getAddressLine2());
        appendSnapshot(builder, address.getSubdistrict());
        appendSnapshot(builder, address.getDistrict());
        appendSnapshot(builder, address.getProvince());
        appendSnapshot(builder, address.getPostcode());
        appendSnapshot(builder, address.getCountry());
        return builder.toString().trim();
    }

    private void applyCustomerSnapshot(InvoiceEntity invoice, SalesOrderEntity salesOrder,
                                       QuotationCustomerSnapshotDto supplied) {
        if (supplied != null) {
            invoice.setCustomerNameSnapshot(supplied.getCustomerName());
            invoice.setCustomerTaxIdSnapshot(supplied.getTaxId());
            invoice.setCustomerBranchCodeSnapshot(supplied.getBranchCode());
            invoice.setCustomerBranchNameSnapshot(supplied.getBranchName());
            invoice.setCustomerAddressSnapshot(supplied.getAddress());
            invoice.setCustomerContactSnapshot(supplied.getContactName());
            invoice.setCustomerPhoneSnapshot(supplied.getContactNumber());
            return;
        }

        invoice.setCustomerNameSnapshot(salesOrder == null ? null : salesOrder.getCustomerNameSnapshot());
        invoice.setCustomerTaxIdSnapshot(salesOrder == null ? null : salesOrder.getCustomerTaxIdSnapshot());
        invoice.setCustomerBranchCodeSnapshot(salesOrder == null ? null : salesOrder.getCustomerBranchCodeSnapshot());
        invoice.setCustomerBranchNameSnapshot(salesOrder == null ? null : salesOrder.getCustomerBranchNameSnapshot());
        invoice.setCustomerAddressSnapshot(salesOrder == null ? null : salesOrder.getCustomerAddressSnapshot());
        invoice.setCustomerContactSnapshot(salesOrder == null ? null : salesOrder.getCustomerContactSnapshot());
        invoice.setCustomerPhoneSnapshot(salesOrder == null ? null : salesOrder.getCustomerPhoneSnapshot());
    }

    private QuotationCustomerSnapshotDto toCustomerSnapshot(InvoiceEntity invoice) {
        QuotationCustomerSnapshotDto snapshot = new QuotationCustomerSnapshotDto();
        if (invoice.getCustomerNameSnapshot() != null) {
            snapshot.setCustomerName(invoice.getCustomerNameSnapshot());
            snapshot.setTaxId(invoice.getCustomerTaxIdSnapshot());
            snapshot.setBranchCode(invoice.getCustomerBranchCodeSnapshot());
            snapshot.setBranchName(invoice.getCustomerBranchNameSnapshot());
            snapshot.setAddress(invoice.getCustomerAddressSnapshot());
            snapshot.setContactName(invoice.getCustomerContactSnapshot());
            snapshot.setContactNumber(invoice.getCustomerPhoneSnapshot());
            return snapshot;
        }
        CustomerEntity customer = invoice.getCustomer();
        snapshot.setCustomerName(customer == null ? null : customer.getCustomerName());
        snapshot.setTaxId(customer == null ? null : customer.getTaxId());
        snapshot.setBranchCode(customer == null ? null : customer.getBranchNumber());
        snapshot.setBranchName(customer == null ? null : customer.getBranchName());
        snapshot.setAddress(buildFullAddress(invoice.getCustomerAddress()));
        snapshot.setContactName(invoice.getCustomerContact() == null ? null : invoice.getCustomerContact().getContactName());
        snapshot.setContactNumber(invoice.getCustomerContact() == null ? null : invoice.getCustomerContact().getContactNumber());
        return snapshot;
    }

    private String buildSalesNameSnapshot(EmployeeEntity sales) {
        if (sales == null) {
            return null;
        }
        return com.nutalig.utils.EmployeeDisplayNameUtil.formatFullname(sales);
    }

    private void appendSnapshot(StringBuilder builder, String value) {
        if (StringUtils.isBlank(value)) {
            return;
        }
        if (builder.length() > 0) {
            builder.append(' ');
        }
        builder.append(value.trim());
    }

    private void recordCreateInvoiceActivity(InvoiceEntity entity, String userId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("salesOrderNo", entity.getSalesOrder() != null ? entity.getSalesOrder().getSalesOrderNo() : null);
        detail.put("quotationNo", entity.getQuotationNo());
        detail.put("status", entity.getStatus());
        detail.put("customerId", entity.getCustomer() != null ? entity.getCustomer().getId() : null);
        detail.put("salesId", entity.getSales() != null ? entity.getSales().getEmployeeId() : null);
        detail.put("itemCount", entity.getItems() != null ? entity.getItems().size() : 0);
        detail.put("subTotal", entity.getSubTotal());
        detail.put("vat", entity.getVat());
        detail.put("grandTotal", entity.getGrandTotal());

        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                entity.getInvoiceNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.CREATE,
                ActivitySource.API,
                "สร้าง Invoice เลขที่ " + entity.getInvoiceNo(),
                detail
        );
    }

    private void applySummaryOverride(InvoiceEntity entity, CreateInvoiceRequest request) {
        if (request == null) {
            return;
        }

        boolean hasSummaryOverride = request.getSubTotal() != null
                || request.getDiscount() != null
                || request.getAmount() != null
                || request.getVat() != null
                || request.getGrandTotal() != null;

        if (!hasSummaryOverride) {
            return;
        }

        if (request.getSubTotal() != null) {
            entity.setSubTotal(request.getSubTotal());
        }

        if (request.getDiscount() != null) {
            entity.setDiscount(request.getDiscount());
        }

        entity.setFreight(BigDecimal.ZERO);

        BigDecimal remainingAmount = defaultIfNull(entity.getSubTotal())
                .subtract(defaultIfNull(entity.getDiscount()));
        if (remainingAmount.compareTo(BigDecimal.ZERO) < 0) {
            remainingAmount = BigDecimal.ZERO;
        }

        BigDecimal depositAmount = request.getAmount() != null ? request.getAmount() : remainingAmount;
        if (depositAmount.compareTo(BigDecimal.ZERO) < 0) {
            depositAmount = BigDecimal.ZERO;
        }
        entity.setAmount(depositAmount);

        if (request.getVat() != null) {
            entity.setVat(request.getVat());
        }

        BigDecimal calculatedGrandTotal = depositAmount.add(defaultIfNull(entity.getVat()));
        entity.setGrandTotal(calculatedGrandTotal);
        entity.setOutstandingTotal(calculatedGrandTotal);

        if (depositAmount.compareTo(BigDecimal.ZERO) > 0 && defaultIfNull(entity.getVat()).compareTo(BigDecimal.ZERO) > 0) {
            entity.setVatRate(entity.getVat().divide(depositAmount, 4, RoundingMode.HALF_UP));
        } else if (defaultIfNull(entity.getVat()).compareTo(BigDecimal.ZERO) <= 0) {
            entity.setVatRate(BigDecimal.ZERO);
        }
    }

    private BigDecimal defaultIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * Evaluates whether the sales order currently satisfies the same business
     * conditions used when payment approval moves it to READY_FOR_PO.
     *
     * This intentionally does not read salesOrder.procurementStatus. The
     * endpoint is used to recalculate eligibility from invoices and approved
     * payments when the stored status may be stale.
     */
    @Transactional(readOnly = true)
    public boolean canSalesOrderBecomeReadyForProcurement(String salesOrderNo)
            throws DataNotFoundException {
        SalesOrderEntity salesOrder = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));

        if (salesOrder.getStatus() == SalesOrderStatus.CANCELLED
                || salesOrder.getStatus() == SalesOrderStatus.REJECTED) {
            return false;
        }

        return invoiceRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderNo).stream()
                .filter(invoice -> EnumSet.of(InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.PAID)
                        .contains(invoice.getStatus()))
                .filter(this::isFirstInstallmentInvoice)
                .anyMatch(this::hasEnoughApprovedPaymentForProcurement);
    }

    @Transactional(rollbackFor = Exception.class)
    public void markSalesOrderReadyForProcurement(String salesOrderNo, String userId)
            throws DataNotFoundException, InvalidRequestException {
        SalesOrderEntity salesOrder = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));

        // Re-check immediately before changing the status. This protects the
        // write endpoint even when the frontend check was made earlier.
        if (salesOrder.getStatus() == SalesOrderStatus.CANCELLED
                || salesOrder.getStatus() == SalesOrderStatus.REJECTED
                || salesOrder.getProcurementStatus() != ProcurementStatus.NOT_READY
                || !canSalesOrderBecomeReadyForProcurement(salesOrderNo)) {
            throw new InvalidRequestException("Sales order is not ready for purchase order creation.");
        }

        ProcurementStatus beforeStatus = salesOrder.getProcurementStatus();
        salesOrder.setStatus(SalesOrderStatus.READY_FOR_PO);
        salesOrder.setProcurementStatus(ProcurementStatus.READY_FOR_PO);
        salesOrderRepository.save(salesOrder);
        recordReadyForProcurementActivity(salesOrder, beforeStatus, userId);
        procurementNotificationService.notifyReadyForPurchaseOrder(salesOrder, ProcurementStatus.READY_FOR_PO);
    }

    private int defaultRevNo(Integer revNo) {
        return revNo == null ? 0 : revNo;
    }

    private void markSalesOrderReadyForProcurementIfFirstInstallmentPaid(InvoiceEntity invoice, String userId) {
        if (invoice == null || !EnumSet.of(InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.PAID)
                .contains(invoice.getStatus())) {
            return;
        }

        SalesOrderEntity salesOrder = invoice.getSalesOrder();
        if (salesOrder == null || salesOrder.getProcurementStatus() != ProcurementStatus.NOT_READY
                || salesOrder.getStatus() == SalesOrderStatus.CANCELLED
                || salesOrder.getStatus() == SalesOrderStatus.REJECTED
                || !isFirstInstallmentInvoice(invoice)) {
            return;
        }
        if (!hasEnoughApprovedPaymentForProcurement(invoice)) {
            return;
        }

        ProcurementStatus beforeStatus = salesOrder.getProcurementStatus();
        salesOrder.setStatus(SalesOrderStatus.READY_FOR_PO);
        salesOrder.setProcurementStatus(ProcurementStatus.READY_FOR_PO);
        salesOrderRepository.save(salesOrder);
        recordReadyForProcurementActivity(salesOrder, beforeStatus, userId);
        procurementNotificationService.notifyReadyForPurchaseOrder(salesOrder, ProcurementStatus.READY_FOR_PO);
    }

    private boolean hasEnoughApprovedPaymentForProcurement(InvoiceEntity invoice) {
        BigDecimal approvedPaid = invoice.getPayments().stream()
                .filter(payment -> payment.getStatus() == InvoicePaymentStatus.APPROVE)
                .map(payment -> defaultIfNull(payment.getAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal invoiceTotal = defaultIfNull(invoice.getGrandTotal());
        if (invoiceTotal.signum() <= 0) {
            return false;
        }
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            return approvedPaid.compareTo(invoiceTotal) >= 0;
        }
        return invoice.getStatus() == InvoiceStatus.PARTIALLY_PAID
                && approvedPaid.compareTo(invoiceTotal.multiply(PARTIAL_PAYMENT_PROCUREMENT_THRESHOLD)) > 0;
    }

    private boolean isFirstInstallmentInvoice(InvoiceEntity invoice) {
        BigDecimal expectedFirstAmount;
        SalesOrderPaymentScheduleEntity paymentSchedule = invoice.getPaymentSchedule();
        if (paymentSchedule != null) {
            if (!Objects.equals(paymentSchedule.getInstallmentNo(), 1)) {
                return false;
            }
            expectedFirstAmount = defaultIfNull(paymentSchedule.getExpectedAmount())
                    .setScale(2, RoundingMode.HALF_UP);
        } else {
            String paymentTerm = invoice.getCustomerPaymentTerm() != null
                    && invoice.getCustomerPaymentTerm().getId() != null
                    ? StringUtils.trimToEmpty(invoice.getCustomerPaymentTerm().getId().getCode()) : "";
            int firstInstallmentPercent = switch (paymentTerm) {
                case "DEP50" -> 50;
                case "DEP_40_60" -> 40;
                case "DEP30_BBS" -> 30;
                case "DEP35_35_30_BBS" -> 35;
                default -> 100;
            };
            expectedFirstAmount = defaultIfNull(invoice.getSalesOrder().getGrandTotal())
                    .multiply(BigDecimal.valueOf(firstInstallmentPercent))
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        }
        BigDecimal actualAmount = defaultIfNull(invoice.getGrandTotal()).setScale(2, RoundingMode.HALF_UP);
        if (expectedFirstAmount.signum() <= 0 || actualAmount.compareTo(expectedFirstAmount) != 0) {
            return false;
        }
        // There is no installment number on invoices; use the first issued invoice,
        // excluding drafts and cancelled/void documents, as the first installment.
        return invoiceRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(
                        invoice.getSalesOrder().getSalesOrderNo()).stream()
                .filter(item -> Set.of(InvoiceStatus.ISSUED, InvoiceStatus.AWAITING_VALIDATION,
                        InvoiceStatus.PARTIALLY_PAID, InvoiceStatus.PAID).contains(item.getStatus()))
                .min(Comparator.comparing(InvoiceEntity::getCreatedDate,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(InvoiceEntity::getInvoiceNo))
                .map(first -> Objects.equals(first.getInvoiceNo(), invoice.getInvoiceNo()))
                .orElse(false);
    }

    private void recordReadyForProcurementActivity(
            SalesOrderEntity salesOrder,
            ProcurementStatus beforeStatus,
            String userId
    ) {
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("procurementStatus", beforeStatus);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("procurementStatus", salesOrder.getProcurementStatus());

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("before", before);
        detail.put("after", after);
        detail.put("trigger", "FIRST_INSTALLMENT_INVOICE_PAID");

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                salesOrder.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.STATUS_CHANGE,
                ActivitySource.API,
                "แจ้งพร้อมสร้าง Purchase Order สำหรับ Sales Order เลขที่ " + salesOrder.getSalesOrderNo(),
                detail
        );
    }

    private InvoiceDto mapToDto(InvoiceEntity entity) {
        InvoiceDto dto = new InvoiceDto();
        dto.setInvoiceNo(entity.getInvoiceNo());
        dto.setSalesOrderNo(entity.getSalesOrder() != null ? entity.getSalesOrder().getSalesOrderNo() : null);
        dto.setQuotationNo(entity.getQuotationNo());
        dto.setCustomerPurchaseOrderNo(entity.getCustomerPurchaseOrderNo());
        dto.setDocDate(entity.getDocDate() != null ? entity.getDocDate().format(DateUtil.DD_MM_YY) : null);
        dto.setDueDate(entity.getDueDate() != null ? entity.getDueDate().format(DateUtil.DD_MM_YY) : null);
        dto.setDeliveryDate(entity.getDeliveryDate() != null ? entity.getDeliveryDate().format(DateUtil.DD_MM_YY) : null);
        dto.setInstallmentNo(entity.getInstallmentNo());
        dto.setInstallmentCount(entity.getInstallmentCount());
        dto.setPaymentScheduleId(entity.getPaymentSchedule() == null ? null : entity.getPaymentSchedule().getId());
        dto.setStatus(entity.getStatus());
        dto.setStatusReason(entity.getStatusReason());
        dto.setStatusChangedBy(entity.getStatusChangedBy());
        dto.setStatusChangedDate(entity.getStatusChangedDate());
        dto.setStatusProfile(DocumentStatusResolver.resolveInvoice(entity.getStatus(), entity.getPayments()));
        dto.setCurrency(entity.getCurrency());
        dto.setCustomer(customerMapper.toDto(entity.getCustomer()));
        dto.setCustomerAddress(customerMapper.toAddressDto(entity.getCustomerAddress()));
        dto.setCustomerContact(customerMapper.toContactDto(entity.getCustomerContact()));
        dto.setCustomerSnapshot(toCustomerSnapshot(entity));
        dto.setSaleAccount(employeeMapper.toDto(entity.getSales()));
        dto.setCoSaleId(entity.getCoSalesId());
        dto.setSubTotal(entity.getSubTotal());
        dto.setDiscount(entity.getDiscount());
        dto.setFreight(entity.getFreight());
        dto.setAmount(entity.getAmount());
        dto.setCommission(entity.getCommission());
        dto.setVatRate(entity.getVatRate());
        dto.setVat(entity.getVat());
        dto.setGrandTotal(entity.getGrandTotal());
        dto.setPaidTotal(entity.getPaidTotal());
        dto.setOutstandingTotal(entity.getOutstandingTotal());
        dto.setRemark(entity.getRemark());
        dto.setRevNo(entity.getRevNo());
        dto.setCustomerNameSnapshot(entity.getCustomerNameSnapshot());
        dto.setCustomerTaxIdSnapshot(entity.getCustomerTaxIdSnapshot());
        dto.setCustomerBranchCodeSnapshot(entity.getCustomerBranchCodeSnapshot());
        dto.setCustomerBranchNameSnapshot(entity.getCustomerBranchNameSnapshot());
        dto.setCustomerAddressSnapshot(entity.getCustomerAddressSnapshot());
        dto.setCustomerContactSnapshot(entity.getCustomerContactSnapshot());
        dto.setCustomerPhoneSnapshot(entity.getCustomerPhoneSnapshot());
        dto.setCustomerPaymentTerm(systemConfigMapper.toDto(entity.getCustomerPaymentTerm()));
        dto.setSalesNameSnapshot(entity.getSalesNameSnapshot());
        dto.setRequiredApprove(entity.getRequiredApprove());
        dto.setRequiredApproveReason(entity.getRequiredApproveReason());
        dto.setRequiredApproveStatus(entity.getRequiredApproveStatus());
        dto.setRequestRequiredApprovedBy(entity.getRequestRequiredApprovedBy());
        dto.setRequestRequiredApprovedDate(entity.getRequestRequiredApprovedDate());
        dto.setApprovedBy(entity.getApprovedBy());
        dto.setApprovedDate(entity.getApprovedDate());
        dto.setRejectedBy(entity.getRejectedBy());
        dto.setRejectedDate(entity.getRejectedDate());
        dto.setRejectReason(entity.getRejectReason());
        dto.setCreatedBy(userMapper.toDto(entity.getCreatedBy()));
        dto.setUpdatedBy(userMapper.toDto(entity.getUpdatedBy()));

        List<InvoiceDetailDto> items = new ArrayList<>();
        for (InvoiceDetailEntity detail : entity.getItems()) {
            InvoiceDetailDto item = new InvoiceDetailDto();
            item.setId(detail.getId());
            item.setSalesOrderDetailId(detail.getSalesOrderDetail() != null ? detail.getSalesOrderDetail().getId() : null);
            item.setLineNo(detail.getLineNo());
            item.setName(detail.getName());
            item.setType(detail.getType());
            item.setCapacity(detail.getCapacity());
            item.setSize(detail.getSize());
            item.setSpec(detail.getSpec());
            item.setUnitPrice(detail.getUnitPrice());
            item.setQuantity(detail.getQuantity());
            item.setAmount(detail.getAmount());
            item.setImageUrl(detail.getImageUrl());
            items.add(item);
        }
        dto.setItems(items);

        List<InvoicePaymentDto> payments = new ArrayList<>();
        for (InvoicePaymentEntity payment : entity.getPayments()) {
            InvoicePaymentDto paymentDto = new InvoicePaymentDto();
            paymentDto.setId(payment.getId());
            paymentDto.setPaymentDate(payment.getPaymentDate());
            paymentDto.setAmount(payment.getAmount());
            paymentDto.setReceivedAmount(payment.getReceivedAmount());
            paymentDto.setUnallocatedAmount(payment.getUnallocatedAmount());
            paymentDto.setPaymentMethod(payment.getPaymentMethod());
            paymentDto.setChequeBank(payment.getChequeBank());
            paymentDto.setChequeNo(payment.getChequeNo());
            paymentDto.setChequeDate(payment.getChequeDate());
            paymentDto.setChequeBranch(payment.getChequeBranch());
            paymentDto.setSlipFileName(payment.getSlipFileName());
            paymentDto.setSlipFileUrl(payment.getSlipFileUrl());
            paymentDto.setSlipFiles(payment.getSlipFiles() == null
                    ? List.of()
                    : payment.getSlipFiles().stream().map(this::mapToSlipFileDto).toList());
            paymentDto.setReceiptNo(payment.getReceiptNo());
            paymentDto.setStatus(payment.getStatus());
            paymentDto.setCreatedBy(userMapper.toDto(payment.getCreatedBy()));
            paymentDto.setUpdatedBy(userMapper.toDto(payment.getUpdatedBy()));
            paymentDto.setCreatedDate(payment.getCreatedDate());
            paymentDto.setUpdatedDate(payment.getUpdatedDate());
            payments.add(paymentDto);
        }
        dto.setPayments(payments);
        return dto;
    }

    private InvoiceDocumentDto buildInvoiceDocumentDto(
            InvoiceEntity invoiceEntity,
            Boolean aFalse,
            TemplateLanguage language
    ) {
        InvoiceDocumentDto dto = new InvoiceDocumentDto();
        dto.setDocNo(invoiceEntity.getInvoiceNo());
        dto.setDocDate(invoiceEntity.getDocDate() != null ? invoiceEntity.getDocDate().format(DateUtil.DD_MM_YY) : null);
        dto.setIsCopy(aFalse);
        dto.setQuotationNo(invoiceEntity.getQuotationNo());
        dto.setSalesOrderNo(invoiceEntity.getSalesOrder().getSalesOrderNo());
        dto.setDueDate(invoiceEntity.getDueDate() != null ?invoiceEntity.getDueDate().format(DateUtil.DD_MM_YY) : null);
        dto.setDeliveryDate(invoiceEntity.getDeliveryDate() != null ? invoiceEntity.getDeliveryDate().format(DateUtil.DD_MM_YY) : null);
        dto.setDepositLabel(buildDepositLabel(invoiceEntity, language));
        dto.setDepositDate(invoiceEntity.getDocDate() != null
                ? invoiceEntity.getDocDate().format(DateUtil.DD_MM_YY)
                : null);
        dto.setAmount(invoiceEntity.getAmount());
        dto.setDiscount(invoiceEntity.getDiscount());
        dto.setGrandTotal(invoiceEntity.getGrandTotal());
        dto.setFreight(invoiceEntity.getFreight());
        dto.setSubTotal(invoiceEntity.getSubTotal());
        dto.setVat(invoiceEntity.getVat());
        dto.setRemark(invoiceEntity.getRemark());
        dto.setThaiBahtText(ThaiBahtText.convertBahtText(defaultIfNull(invoiceEntity.getGrandTotal())));

        QuotationCustomerSnapshotDto customerSnapshot = toCustomerSnapshot(invoiceEntity);
        dto.setCustName(customerSnapshot.getCustomerName()
                + (StringUtils.isBlank(customerSnapshot.getBranchCode()) ? "" : " (" + customerSnapshot.getBranchCode() + ")"));
        dto.setCustTaxId(customerSnapshot.getTaxId());
        dto.setCustAddress(customerSnapshot.getAddress());
        dto.setCustMobileNo(customerSnapshot.getContactNumber());
        dto.setSalesId(invoiceEntity.getSales() != null ? invoiceEntity.getSales().getEmployeeId() : null);
        dto.setSalesName(
                invoiceEntity.getSales() != null
                        ? buildSalesNameSnapshot(invoiceEntity.getSales())
                        : invoiceEntity.getSalesNameSnapshot()
        );
        dto.setSalesMobileNo(invoiceEntity.getSales() != null ? invoiceEntity.getSales().getPhoneNumber() : null);
        dto.setSalesNickname(invoiceEntity.getSales() != null ? invoiceEntity.getSales().getNickName() : null);
        dto.setCoSalesId(invoiceEntity.getCoSalesId());

        if (defaultIfNull(invoiceEntity.getVatRate()).compareTo(BigDecimal.ZERO) == 0) {
            List<SystemConfigDto> noVatConfig = systemConfigService.getSystemConfigByGroupCode(SystemConstant.REPORT_NO_VAT);
            dto.setBankName(systemConfigService.getConfig(noVatConfig, "BANK_NAME", language));
            dto.setAccountName(systemConfigService.getConfig(noVatConfig, "ACCOUNT_NAME", language));
            dto.setAccountNo(systemConfigService.getConfig(noVatConfig, "ACCOUNT_NO", language));
        } else {
            List<SystemConfigDto> vatConfig = systemConfigService.getSystemConfigByGroupCode(SystemConstant.REPORT_VAT);
            dto.setBankName(systemConfigService.getConfig(vatConfig, "BANK_NAME", language));
            dto.setAccountName(systemConfigService.getConfig(vatConfig, "ACCOUNT_NAME", language));
            dto.setAccountNo(systemConfigService.getConfig(vatConfig, "ACCOUNT_NO", language));
        }

        dto.setItems(getItemDocumentDtos(invoiceEntity));

        return dto;
    }

    private String buildDepositLabel(InvoiceEntity invoiceEntity, TemplateLanguage language) {
        Integer installmentNo = invoiceEntity.getInstallmentNo();
        if (installmentNo == null) return null;

        Integer installmentCount = invoiceEntity.getInstallmentCount();
        String installment = installmentCount == null
                ? installmentNo.toString()
                : installmentNo + "/" + installmentCount;
        return language == TemplateLanguage.EN
                ? "Deposit " + installment
                : "มัดจำงวดที่ " + installment;
    }

    private String buildFullAddress(CustomerAddressEntity address) {
        if (address == null) {
            return null;
        }

        boolean isBangkok = "กรุงเทพมหานคร".equals(address.getProvince());
        String subdistrictPrefix = isBangkok ? "แขวง" : "ตำบล";
        String districtPrefix = isBangkok ? "เขต" : "อำเภอ";

        StringBuilder sb = new StringBuilder();
        appendSnapshot(sb, address.getAddressLine1());
        appendSnapshot(sb, address.getAddressLine2());

        if (address.getSubdistrict() != null) {
            appendSnapshot(sb, subdistrictPrefix + address.getSubdistrict());
        }

        if (address.getDistrict() != null) {
            appendSnapshot(sb, districtPrefix + address.getDistrict());
        }

        if (address.getProvince() != null) {
            appendSnapshot(sb, isBangkok ? address.getProvince() : "จังหวัด" + address.getProvince());
        }

        appendSnapshot(sb, address.getPostcode());
        return sb.toString().trim();
    }

    private List<InvoiceItemDocumentDto> getItemDocumentDtos(InvoiceEntity invoiceEntity) {
        List<InvoiceItemDocumentDto> itemDocuments = new ArrayList<>();
        for (InvoiceDetailEntity detail : invoiceEntity.getItems()) {
            InvoiceItemDocumentDto item = new InvoiceItemDocumentDto();
            item.setSku("PRE ORDER");
            item.setNo(detail.getLineNo());
            item.setName(detail.getName());
            item.setType(detail.getType());
            item.setCapacity(detail.getCapacity());
            item.setSize(detail.getSize());
            item.setSpec(detail.getSpec());
            item.setPrice(detail.getUnitPrice());
            item.setQuantity(detail.getQuantity());
            item.setAmount(detail.getAmount());
            itemDocuments.add(item);
        }

        return itemDocuments;
    }

    private void recordReceivePaymentActivity(
            InvoiceEntity invoice,
            InvoicePaymentEntity payment,
            BigDecimal beforePaidTotal,
            BigDecimal beforeOutstandingTotal,
            InvoiceStatus beforeStatus,
            String userId
    ) {
        Map<String, Object> detail = new LinkedHashMap<>();

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", beforeStatus);
        before.put("paidTotal", beforePaidTotal);
        before.put("outstandingTotal", beforeOutstandingTotal);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", invoice.getStatus());
        after.put("paidTotal", invoice.getPaidTotal());
        after.put("outstandingTotal", invoice.getOutstandingTotal());
        after.put("paymentDate", payment.getPaymentDate());
        after.put("paymentAmount", payment.getAmount());
        after.put("paymentMethod", payment.getPaymentMethod());
        after.put("chequeBank", payment.getChequeBank());
        after.put("chequeNo", payment.getChequeNo());
        after.put("chequeDate", payment.getChequeDate());
        after.put("chequeBranch", payment.getChequeBranch());
        after.put("slipFileName", payment.getSlipFileName());
        after.put("slipFileUrl", payment.getSlipFileUrl());
        after.put("slipFiles", payment.getSlipFiles() == null
                ? List.of()
                : payment.getSlipFiles().stream().map(this::mapToSlipFileActivity).toList());

        detail.put("before", before);
        detail.put("after", after);

        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                invoice.getInvoiceNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.RECEIVE_PAYMENT,
                ActivitySource.API,
                "รับชำระเงิน Invoice เลขที่ " + invoice.getInvoiceNo(),
                detail
        );
    }

    private List<MultipartFile> resolveSlipFiles(MultipartFile[] slipFiles, MultipartFile slipFile) {
        List<MultipartFile> files = new ArrayList<>();
        if (slipFiles != null) {
            for (MultipartFile file : slipFiles) {
                if (file != null && !file.isEmpty()) {
                    files.add(file);
                }
            }
        }
        if (slipFile != null && !slipFile.isEmpty()) {
            files.add(slipFile);
        }
        return files;
    }

    private InvoicePaymentSlipFileDto mapToSlipFileDto(InvoicePaymentAttachmentEntity attachment) {
        InvoicePaymentSlipFileDto dto = new InvoicePaymentSlipFileDto();
        dto.setId(attachment.getId());
        dto.setFileName(attachment.getFileName());
        dto.setOriginalFileName(attachment.getOriginalFileName());
        dto.setFileUrl(attachment.getFileUrl());
        dto.setContentType(attachment.getContentType());
        dto.setFileSize(attachment.getFileSize());
        dto.setSortOrder(attachment.getSortOrder());
        dto.setCreatedDate(attachment.getCreatedDate());
        dto.setUpdatedDate(attachment.getUpdatedDate());
        return dto;
    }

    private Map<String, Object> mapToSlipFileActivity(InvoicePaymentAttachmentEntity attachment) {
        Map<String, Object> file = new LinkedHashMap<>();
        file.put("id", attachment.getId());
        file.put("fileName", attachment.getFileName());
        file.put("originalFileName", attachment.getOriginalFileName());
        file.put("fileUrl", attachment.getFileUrl());
        file.put("contentType", attachment.getContentType());
        file.put("fileSize", attachment.getFileSize());
        file.put("sortOrder", attachment.getSortOrder());
        return file;
    }

    private void sendAwaitingValidationNotifications(InvoiceEntity invoice, InvoicePaymentEntity payment) {
        try {
            List<UserEntity> adminUsers = userRepository.findByRoleIn(List.of("ADMIN")).stream()
                    .filter(user -> Status.ACTIVE.equals(user.getStatus()))
                    .filter(user -> StringUtils.isNotBlank(user.getLineUserId()))
                    .filter(user -> user.getEmployeeEntity() != null
                            && user.getEmployeeEntity().getPosition() != null
                            && user.getEmployeeEntity().getPosition().getId() != null
                            && ACCOUNTING_ADMIN_POSITION_CODE.equals(user.getEmployeeEntity().getPosition().getId().getCode()))
                    .toList();

            if (adminUsers.isEmpty()) {
                log.warn("No active ADMIN users with LINE binding found for invoice {}", invoice.getInvoiceNo());
                return;
            }
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("altText", "มีรายการรับชำระเงินรอตรวจสอบ " + invoice.getInvoiceNo());
            placeholders.put("title", "รอตรวจสอบการรับชำระเงิน");
            placeholders.put(
                    "detail",
                    String.format(
                            "Invoice %s ของ %s มียอดรับชำระ %s บาท และอยู่ในสถานะรอตรวจสอบ",
                            StringUtils.defaultString(invoice.getInvoiceNo(), "-"),
                            invoice.getCustomer() != null
                                    ? StringUtils.defaultString(invoice.getCustomer().getCustomerName(), "-")
                                    : "-",
                            String.format(
                                    "%,.2f",
                                    defaultIfNull(invoice.getPaidTotal()).setScale(2, RoundingMode.HALF_UP)
                            )
                    )
            );
            placeholders.put("detailUrl", buildAwaitingValidationUrl(invoice.getInvoiceNo(), payment.getId()));

            JsonNode message = renderNotificationTemplate(placeholders);
            for (UserEntity adminUser : adminUsers) {
                try {
                    lineMessageService.sendFlexMessage(adminUser.getLineUserId(), message);
                } catch (Exception exception) {
                    log.warn("Cannot send awaiting validation notification to admin {}", adminUser.getId(), exception);
                }
            }
        } catch (Exception exception) {
            log.warn("Cannot send awaiting validation notifications for invoice {}", invoice.getInvoiceNo(), exception);
        }
    }

    private JsonNode renderNotificationTemplate(Map<String, String> placeholders) throws Exception {
        ClassPathResource resource = new ClassPathResource("line/notification.json");
        try (InputStream inputStream = resource.getInputStream()) {
            String template = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            String rendered = template;
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                rendered = rendered.replace("${" + entry.getKey() + "}", StringUtils.defaultString(entry.getValue()));
            }
            return objectMapper.readTree(rendered);
        }
    }

    private String buildAwaitingValidationUrl(String invoiceNo, Long paymentId) throws InvalidRequestException {
        String token = buildAwaitingValidationToken(invoiceNo, paymentId);
        return UriComponentsBuilder.fromUriString(buildFrontendBaseUrl())
                .path("/invoice-awaiting-validation")
                .queryParam("token", token)
                .build()
                .toUriString();
    }

    private String buildAwaitingValidationToken(String invoiceNo, Long paymentId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CLAIM_ACTION, ACTION_AWAITING_VALIDATION_VIEW);
        claims.put(CLAIM_PAYMENT_ID, paymentId);
        String subject = invoiceNo + AWAITING_VALIDATION_SUBJECT_SEPARATOR + paymentId;
        String token = JwtUtil.generateToken(subject, claims, AWAITING_VALIDATION_TOKEN_EXPIRATION_SECONDS);
        log.info(
                "Build awaiting validation token invoiceNo={}, paymentId={}, subject={}, token={}",
                invoiceNo,
                paymentId,
                subject,
                token
        );
        return token;
    }

    private AwaitingValidationTokenClaims parseAwaitingValidationToken(String token) throws InvalidRequestException {
        if (StringUtils.isBlank(token) || !JwtUtil.isValid(token)) {
            throw new InvalidRequestException("Awaiting validation token is invalid or expired.");
        }

        String action = JwtUtil.getClaim(token, CLAIM_ACTION);
        String subject = JwtUtil.getSubject(token);
        String paymentIdValue = JwtUtil.getClaim(token, CLAIM_PAYMENT_ID);
        log.info(
                "Parse awaiting validation token action={}, subject={}, paymentId={}, token={}",
                action,
                subject,
                paymentIdValue,
                token
        );
        if (!StringUtils.equalsIgnoreCase(ACTION_AWAITING_VALIDATION_VIEW, action)) {
            throw new InvalidRequestException("Awaiting validation token action mismatch.");
        }

        try {
            subject = StringUtils.trimToNull(subject);
            if (StringUtils.isNotBlank(subject) && subject.contains(AWAITING_VALIDATION_SUBJECT_SEPARATOR)) {
                String[] parts = subject.split("\\Q" + AWAITING_VALIDATION_SUBJECT_SEPARATOR + "\\E", 2);
                if (parts.length == 2 && StringUtils.isNotBlank(parts[0]) && StringUtils.isNotBlank(parts[1])) {
                    return new AwaitingValidationTokenClaims(parts[0], Long.valueOf(parts[1]));
                }
            }

            String invoiceNo = subject;
            if (StringUtils.isBlank(invoiceNo) || StringUtils.isBlank(paymentIdValue)) {
                throw new InvalidRequestException("Awaiting validation token payload is invalid.");
            }

            return new AwaitingValidationTokenClaims(invoiceNo, Long.valueOf(paymentIdValue));
        } catch (NumberFormatException exception) {
            throw new InvalidRequestException("Awaiting validation token payload is invalid.");
        }
    }

    private InvoicePaymentEntity resolvePayment(InvoiceEntity invoice, Long paymentId) throws DataNotFoundException {
        return invoice.getPayments().stream()
                .filter(item -> Objects.equals(item.getId(), paymentId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Invoice payment " + paymentId + " not found."));
    }

    private void updateAllocationStatuses(InvoicePaymentEntity payment, String status) {
        if (payment == null || payment.getAllocations() == null) return;
        payment.getAllocations().forEach(allocation -> allocation.setStatus(status));
    }

    private InvoiceStatus resolveValidatedInvoiceStatus(InvoiceEntity invoice) {
        BigDecimal paidTotal = defaultIfNull(invoice.getPaidTotal());
        BigDecimal outstandingTotal = defaultIfNull(invoice.getOutstandingTotal());

        if (paidTotal.compareTo(BigDecimal.ZERO) <= 0) {
            return InvoiceStatus.ISSUED;
        }
        if (outstandingTotal.compareTo(BigDecimal.ZERO) <= 0) {
            return InvoiceStatus.PAID;
        }
        return InvoiceStatus.PARTIALLY_PAID;
    }

    private void recordAwaitingValidationDecisionActivity(
            InvoiceEntity invoice,
            InvoicePaymentEntity payment,
            ActivityAction action,
            String summary
    ) {
        activityHistoryService.record(
                ActivityEntityType.INVOICE,
                invoice.getInvoiceNo(),
                PUBLIC_TOKEN_ACTOR,
                ActivityActorType.SYSTEM,
                action,
                ActivitySource.WEB,
                summary + " Invoice เลขที่ " + invoice.getInvoiceNo(),
                Map.of(
                        "paymentId", payment.getId(),
                        "paymentAmount", payment.getAmount(),
                        "paymentStatus", payment.getStatus(),
                        "invoiceStatus", invoice.getStatus()
                )
        );
    }

    private record AwaitingValidationTokenClaims(String invoiceNo, Long paymentId) {}

    private String buildFrontendBaseUrl() throws InvalidRequestException {
        String loginSuccessUrl = lineConfiguration.getLoginSuccessUrl();
        if (StringUtils.isBlank(loginSuccessUrl)) {
            throw new InvalidRequestException("LINE frontend redirect URL is not configured");
        }
        URI uri = URI.create(loginSuccessUrl);
        return uri.getScheme() + "://" + uri.getAuthority();
    }
}
