package com.nutalig.service;

import com.nutalig.constant.Currency;
import com.nutalig.constant.*;
import com.nutalig.controller.file.response.UploadFileResponse;
import com.nutalig.controller.request.DocumentRequest;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;
import com.nutalig.controller.salesorder.request.*;
import com.nutalig.dto.SalesOrderAttachmentDto;
import com.nutalig.dto.SalesOrderDetailDto;
import com.nutalig.dto.SalesOrderDto;
import com.nutalig.dto.QuotationCustomerSnapshotDto;
import com.nutalig.dto.SystemConfigDto;
import com.nutalig.dto.document.DownloadDocumentDto;
import com.nutalig.dto.document.SalesOrderDocumentDto;
import com.nutalig.dto.document.SalesOrderItemDocumentDto;
import com.nutalig.dto.document.TermAndConditionDocumentDto;
import com.nutalig.entity.*;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.mapper.CustomerMapper;
import com.nutalig.mapper.EmployeeMapper;
import com.nutalig.mapper.SupplierMapper;
import com.nutalig.mapper.SystemConfigMapper;
import com.nutalig.mapper.UserMapper;
import com.nutalig.repository.*;
import com.nutalig.utils.DateUtil;
import com.nutalig.utils.DocumentStatusResolver;
import com.nutalig.utils.ExcelUtil;
import com.nutalig.utils.PdfMergeUtil;
import com.nutalig.utils.RfqAttachmentUtil;
import com.nutalig.utils.ThaiBahtText;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;

import static com.nutalig.constant.BusinessConstant.DocumentPrefix.SALES_ORDER_PREFIX;
import static com.nutalig.constant.BusinessConstant.VAT_RATE;
import static com.nutalig.constant.SystemConstant.REPORT_ROW;
import static com.nutalig.repository.specification.SalesOrderSpecification.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class SalesOrderService {
    private static final Set<SalesOrderStatus> EXCLUDED_CUSTOMER_ORDER_TOTAL_STATUSES =
            EnumSet.of(SalesOrderStatus.REJECTED, SalesOrderStatus.CANCELLED);
    private static final Set<SalesOrderStatus> CANCELLABLE_SALES_ORDER_STATUSES =
            EnumSet.of(SalesOrderStatus.DRAFT, SalesOrderStatus.CREATED, SalesOrderStatus.WAITING_PAYMENT, SalesOrderStatus.READY_FOR_PO);
    private static final String SALES_ADMIN_POSITION_CODE = "SALES_ADMIN";

    private final GeneratedIdSequenceService generatedIdSequenceService;
    private final SalesOrderRepository salesOrderRepository;
    private final InvoiceRepository invoiceRepository;
    private final ReceiptRepository receiptRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final RequestPriceHeaderRepository requestPriceHeaderRepository;
    private final RequestPriceDetailRepository requestPriceDetailRepository;
    private final RequestPriceTierSplitRepository requestPriceTierSplitRepository;
    private final RFQService rfqService;
    private final RequestPriceTierRepository requestPriceTierRepository;
    private final RfqSupplierQuoteTierRepository supplierQuoteTierRepository;
    private final QuotationRepository quotationRepository;
    private final CustomerRepository customerRepository;
    private final CustomerTierService customerTierService;
    private final CustomerAnnualSalesService customerAnnualSalesService;
    private final SalesPerformanceService salesPerformanceService;
    private final EmployeeRepository employeeRepository;
    private final SupplierRepository supplierRepository;
    private final UserRepository userRepository;
    private final CustomerMapper customerMapper;
    private final EmployeeMapper employeeMapper;
    private final SupplierMapper supplierMapper;
    private final SystemConfigMapper systemConfigMapper;
    private final UserMapper userMapper;
    private final ApprovalService approvalService;
    private final ActivityHistoryService activityHistoryService;
    private final LineMessageService lineMessageService;
    private final SystemConfigService systemConfigService;
    private final ReportService reportService;
    private final FileStorageService fileStorageService;
    private final SalesOrderAttachmentRepository salesOrderAttachmentRepository;
    private final SalesOrderItemShippingService salesOrderItemShippingService;
    private final SalesOrderPaymentScheduleService salesOrderPaymentScheduleService;
    private final CustomerFeedbackSurveyService customerFeedbackSurveyService;

    record SalesOrderSummary(
            BigDecimal subTotal,
            BigDecimal productSubTotal,
            BigDecimal totalFreight,
            BigDecimal vat,
            BigDecimal grandTotal
    ) {}

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderEntity createSalesOrder(CreateSalesOrderRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        validateCreateRequest(request);
        log.info("Create sales order for customer {} by {}", request.getCustomerId(), userId);

        CustomerEntity customer = resolveCustomer(request.getCustomerId());
        CustomerAddressEntity customerAddress = resolveCustomerAddress(customer, request.getCustomerAddressId());
        CustomerContactEntity customerContact = resolveCustomerContact(customer, request.getCustomerContactId());
        EmployeeEntity sales = resolveSales(request.getSalesId());
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        String salesOrderNo = generateSalesOrderNo();
        LocalDate today = LocalDate.now(DateUtil.getTimeZone());
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        SalesOrderStatus status = resolveCreateStatus(request.getStatus());

        SalesOrderEntity entity = new SalesOrderEntity();
        entity.setSalesOrderNo(salesOrderNo);
        entity.setQuotationNo(request.getQuotationNo());
        entity.setCustomerPurchaseOrderNo(StringUtils.trimToNull(request.getCustomerPurchaseOrderNo()));
        entity.setDocDate(request.getDocDate() == null ? today : request.getDocDate());
        entity.setExpireDate(request.getExpireDate() == null ? today.plusDays(7) : request.getExpireDate());
        entity.setDeliveryDate(request.getDeliveryDate());
        entity.setStatus(status);
        entity.setCurrency(Currency.THB);
        entity.setCustomer(customer);
        entity.setCustomerAddress(customerAddress);
        entity.setCustomerContact(customerContact);
        applyCustomerSnapshot(entity, customer, customerAddress, customerContact,
                request.getCustomerBranchCode(), request.getCustomerSnapshot());
        entity.setSales(sales);
        entity.setCoSalesId(request.getCoSaleId());
        entity.setCoSaleCommission(request.getCoSaleCommission());
        entity.setDiscount(defaultIfNull(request.getDiscount()));
        entity.setFreight(BigDecimal.ZERO);
        entity.setShippingType(normalizeShippingType(request.getShippingType()));
        entity.setShipping(request.getShipping());
        entity.setRequestCoa(Boolean.TRUE.equals(request.getRequestCoa()));
        entity.setRequestPo(Boolean.TRUE.equals(request.getRequestPo()));
        entity.setPaymentScheduleDate(request.getPaymentScheduleDate());
        String createPaymentTerm = StringUtils.trimToNull(request.getPaymentTerm());
        entity.setPaymentTerm(createPaymentTerm == null
                ? customer.getCustomerPaymentTerm()
                : resolveCustomerPaymentTerm(createPaymentTerm));
        entity.setVatRate(Boolean.TRUE.equals(request.getIsVat()) ? VAT_RATE : BigDecimal.ZERO);
        entity.setProcurementStatus(ProcurementStatus.NOT_READY);
        entity.setPaymentStatus(SalesOrderPaymentStatus.UNPAID);
        entity.setPaidTotal(BigDecimal.ZERO);
        entity.setOutstandingTotal(BigDecimal.ZERO);
        String remark = StringUtils.trimToNull(request.getRemark());
        if (remark == null && StringUtils.isNotBlank(request.getQuotationNo())) {
            remark = quotationRepository.findById(request.getQuotationNo().trim())
                    .map(QuotationEntity::getRemark)
                    .map(StringUtils::trimToNull)
                    .orElse(null);
        }
        entity.setRemark(remark);
        entity.setRevNo(0);
        entity.setCreatedDate(now);
        entity.setCreatedBy(user);
        entity.setUpdatedDate(now);
        entity.setUpdatedBy(user);

        int lineNo = 1;
        for (CreateSalesOrderDetailRequest itemRequest : request.getItems()) {
            SalesOrderDetailEntity detail = buildDetail(entity, itemRequest, lineNo++);
            entity.getItems().add(detail);
        }

        SalesOrderSummary summary = calculate(request.getItems(), entity.getDiscount(), request.getIsVat());
        entity.setFreight(summary.totalFreight());
        entity.setSubTotal(summary.subTotal());
        entity.setAmount(summary.productSubTotal());
        entity.setVat(summary.vat());
        entity.setGrandTotal(summary.grandTotal());

        salesOrderPaymentScheduleService.initializeSchedules(entity, now);

        salesOrderRepository.save(entity);
        customerFeedbackSurveyService.ensureForCompletedSalesOrder(entity.getSalesOrderNo());
        refreshCustomerOrderTotal(customer);
        recalculatePaymentSummary(entity.getSalesOrderNo());

        if (SalesOrderStatus.CREATED.equals(request.getStatus())) {
            linkRfq(request.getRfqId(), salesOrderNo, userId, now);
        }

        recordCreateSalesOrderActivity(entity, request, userId);
        if (SalesOrderStatus.DRAFT.equals(status)) {
            sendDraftSalesOrderNotification(entity, userId);
        }

        return entity;
    }

    @Transactional(readOnly = true)
    public SalesOrderDto getSalesOrderById(String salesOrderNo) throws DataNotFoundException {
        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));

        return mapToDto(entity);
    }

    @Transactional(readOnly = true)
    public boolean isReadyForPurchaseOrder(String salesOrderNo) throws DataNotFoundException {
        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        return entity.getStatus() == SalesOrderStatus.READY_FOR_PO;
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto updateSalesOrder(String salesOrderNo, UpdateSalesOrderRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        log.info("Update sales order {} by {}", salesOrderNo, userId);

        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        Integer oldRevNo = entity.getRevNo();
        BigDecimal previousGrandTotal = entity.getGrandTotal();
        Map<String, Object> before = buildSalesOrderSnapshot(entity);

        if (request.getDocDate() != null) {
            entity.setDocDate(request.getDocDate());
        }
        if (request.getExpireDate() != null) {
            entity.setExpireDate(request.getExpireDate());
        }
        if (request.getDeliveryDate() != null) {
            entity.setDeliveryDate(request.getDeliveryDate());
        }
        if (request.getCoSaleId() != null) {
            entity.setCoSalesId(request.getCoSaleId());
        }
        if (request.getDiscount() != null) {
            entity.setDiscount(defaultIfNull(request.getDiscount()));
        }
        if (request.getFreight() != null) {
            entity.setFreight(defaultIfNull(request.getFreight()));
        }
        if (request.getShippingType() != null) {
            entity.setShippingType(normalizeShippingType(request.getShippingType()));
        }
        if (request.getRequestCoa() != null) {
            entity.setRequestCoa(request.getRequestCoa());
        }
        if (request.getRequestPo() != null) {
            entity.setRequestPo(request.getRequestPo());
        }
        if (request.getPaymentScheduleDate() != null) {
            entity.setPaymentScheduleDate(request.getPaymentScheduleDate());
        }
        boolean paymentTermChanged = false;
        if (request.getPaymentTerm() != null) {
            SystemConfigEntity requestedPaymentTerm = resolveCustomerPaymentTerm(request.getPaymentTerm());
            String currentPaymentTerm = entity.getPaymentTerm() != null && entity.getPaymentTerm().getId() != null
                    ? entity.getPaymentTerm().getId().getCode() : null;
            paymentTermChanged = !Objects.equals(currentPaymentTerm, requestedPaymentTerm.getId().getCode());
            if (paymentTermChanged) {
                entity.setPaymentTerm(requestedPaymentTerm);
            }
        }
        if (request.getQuotationNo() != null) {
            entity.setQuotationNo(StringUtils.trimToNull(request.getQuotationNo()));
        }
        if (request.getCustomerPurchaseOrderNo() != null) {
            entity.setCustomerPurchaseOrderNo(StringUtils.trimToNull(request.getCustomerPurchaseOrderNo()));
        }
        if (request.getRemark() != null) {
            entity.setRemark(request.getRemark());
        }
        if (request.getIsVat() != null) {
            entity.setVatRate(Boolean.TRUE.equals(request.getIsVat()) ? VAT_RATE : BigDecimal.ZERO);
        }
        if (request.getItems() != null) {
            replaceSalesOrderItems(entity, request.getItems());
        }
        if (request.getShipping() != null) {
            entity.setShipping(request.getShipping());
        }
        if (request.getCustomerSnapshot() != null) {
            applyCustomerSnapshot(entity, null, null, null, null, request.getCustomerSnapshot());
        }
        BigDecimal calculatedSubTotal = null;
        if (request.getSubTotal() != null) {
            entity.setSubTotal(defaultIfNull(request.getSubTotal()).setScale(2, RoundingMode.HALF_UP));
        }
        if (request.getAmount() != null) {
            entity.setAmount(request.getAmount());
        }
        if (request.getCommission() != null) {
            entity.setCommission(request.getCommission());
        }
        if (request.getCoSaleCommission() != null) {
            entity.setCoSaleCommission(request.getCoSaleCommission());
        }

        if (SalesOrderStatus.DRAFT.equals(entity.getStatus())) {
            entity.setStatus(SalesOrderStatus.CREATED);
        }

        List<UpdateSalesOrderDetailRequest> itemsForCalculate = request.getItems() != null
                ? request.getItems()
                : toUpdateItemRequests(entity.getItems());
        Boolean isVat = request.getIsVat() != null
                ? request.getIsVat()
                : entity.getVatRate() != null && entity.getVatRate().compareTo(BigDecimal.ZERO) > 0;

        SalesOrderSummary summary = calculateForUpdate(itemsForCalculate, entity.getDiscount(), entity.getFreight(), isVat);
        calculatedSubTotal = summary.subTotal();
        BigDecimal effectiveSubTotal = request.getSubTotal() != null
                ? defaultIfNull(request.getSubTotal()).setScale(2, RoundingMode.HALF_UP)
                : calculatedSubTotal;
        BigDecimal taxableAmount = effectiveSubTotal.subtract(defaultIfNull(entity.getDiscount())).max(BigDecimal.ZERO);
        BigDecimal vatAmount = Boolean.TRUE.equals(isVat)
                ? taxableAmount.multiply(VAT_RATE).setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        entity.setSubTotal(effectiveSubTotal);
        entity.setVat(vatAmount);
        entity.setGrandTotal(taxableAmount.add(vatAmount).setScale(2, RoundingMode.HALF_UP));
        if (request.getAmount() == null) {
            entity.setAmount(summary.productSubTotal().subtract(defaultIfNull(entity.getFreight()))
                    .max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
        }
        entity.setRevNo(defaultRevNo(oldRevNo) + 1);
        entity.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        entity.setUpdatedBy(user);

        if (previousGrandTotal == null || previousGrandTotal.compareTo(entity.getGrandTotal()) != 0) {
            salesOrderPaymentScheduleService.recalculateExpectedAmounts(entity);
        }
        if (paymentTermChanged) {
            salesOrderPaymentScheduleService.replaceSchedulesForPaymentTerm(entity);
        }

        salesOrderRepository.save(entity);
        customerFeedbackSurveyService.ensureForCompletedSalesOrder(entity.getSalesOrderNo());
        refreshCustomerOrderTotal(entity.getCustomer());
        salesPerformanceService.refreshForSalesOrder(entity);
        customerAnnualSalesService.refreshForSalesOrder(entity);
        recalculatePaymentSummary(entity.getSalesOrderNo());
        recordUpdateSalesOrderActivity(entity, request, userId, oldRevNo, before);

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto replacePaymentPlan(String salesOrderNo, ReplacePaymentPlanRequest request)
            throws DataNotFoundException, InvalidRequestException {
        return mapToDto(salesOrderPaymentScheduleService.replaceWithCustomPlan(salesOrderNo, request));
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto cancelSalesOrder(String salesOrderNo, CancelSalesOrderRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        if (request == null || StringUtils.isBlank(request.getReason())) {
            throw new InvalidRequestException("Cancellation reason is required");
        }

        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        if (!CANCELLABLE_SALES_ORDER_STATUSES.contains(entity.getStatus())) {
            throw new InvalidRequestException("Sales order status " + entity.getStatus() + " cannot be cancelled");
        }

        boolean hasActivePurchaseOrder = purchaseOrderRepository
                .findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderNo)
                .stream()
                .anyMatch(purchaseOrder -> purchaseOrder.getStatus() != PurchaseOrderStatus.CANCELLED);
        if (hasActivePurchaseOrder) {
            throw new InvalidRequestException("Sales order with an active purchase order cannot be cancelled");
        }

        boolean hasActiveInvoice = invoiceRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderNo)
                .stream()
                .anyMatch(invoice -> invoice.getStatus() != InvoiceStatus.CANCELLED && invoice.getStatus() != InvoiceStatus.VOID);
        if (hasActiveInvoice) {
            throw new InvalidRequestException("Sales order with an active invoice cannot be cancelled");
        }

        boolean hasActiveReceipt = receiptRepository.findBySalesOrderSalesOrderNoOrderByCreatedDateDesc(salesOrderNo)
                .stream()
                .anyMatch(receipt -> receipt.getStatus() != ReceiptStatus.CANCELLED && receipt.getStatus() != ReceiptStatus.VOID);
        if (hasActiveReceipt) {
            throw new InvalidRequestException("Sales order with an active receipt cannot be cancelled");
        }

        BigDecimal approvedPaymentTotal = defaultIfNull(
                invoiceRepository.sumApprovedPaymentAmountBySalesOrderNo(salesOrderNo)
        );
        if (approvedPaymentTotal.compareTo(BigDecimal.ZERO) > 0) {
            throw new InvalidRequestException("Sales order with approved payment cannot be cancelled");
        }

        SalesOrderStatus previousStatus = entity.getStatus();
        Integer oldRevNo = defaultRevNo(entity.getRevNo());
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        entity.setStatus(SalesOrderStatus.CANCELLED);
        entity.setCancelReason(request.getReason().trim());
        entity.setRevNo(oldRevNo + 1);
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now);
        entity = salesOrderRepository.save(entity);
        refreshCustomerOrderTotal(entity.getCustomer());
        salesPerformanceService.refreshForSalesOrder(entity);
        customerAnnualSalesService.refreshForSalesOrder(entity);
        rfqService.rollbackSalesOrderLink(salesOrderNo, entity.getCancelReason(), userId);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("previousStatus", previousStatus);
        detail.put("status", entity.getStatus());
        detail.put("reason", entity.getCancelReason());
        detail.put("oldRevNo", oldRevNo);
        detail.put("newRevNo", entity.getRevNo());
        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                entity.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.STATUS_CHANGE,
                ActivitySource.API,
                "ยกเลิก Sales Order เลขที่ " + entity.getSalesOrderNo(),
                detail
        );

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto addAttachments(String salesOrderNo, List<MultipartFile> attachments, String userId)
            throws Exception {
        if (attachments == null || attachments.isEmpty()) {
            throw new InvalidRequestException("Attachments are required");
        }

        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        attachFiles(entity, attachments, user, now);

        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now);
        salesOrderRepository.save(entity);

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                entity.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "เพิ่มไฟล์แนบของใบยืนยันสั่งซื้อเลขที่ " + entity.getSalesOrderNo(),
                null
        );

        return mapToDto(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto deleteAttachment(String salesOrderNo, Long attachmentId, String userId)
            throws DataNotFoundException {
        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));

        SalesOrderAttachmentEntity attachment = salesOrderAttachmentRepository
                .findByIdAndSalesOrderSalesOrderNoAndActiveTrue(attachmentId, salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order attachment " + attachmentId + " not found."));

        attachment.setActive(Boolean.FALSE);
        attachment.setUpdatedBy(user);
        attachment.setUpdatedDate(ZonedDateTime.now(DateUtil.getTimeZone()));
        salesOrderAttachmentRepository.save(attachment);

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                entity.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.WEB,
                "ลบไฟล์แนบของใบยืนยันสั่งซื้อเลขที่ " + entity.getSalesOrderNo(),
                Map.of(
                        "attachmentId", attachment.getId(),
                        "fileName", attachment.getFileName(),
                        "originalFileName", attachment.getOriginalFileName()
                )
        );

        return mapToDto(entity);
    }

    @Transactional(readOnly = true)
    public Pageable<SalesOrderDto> searchSalesOrders(
            SearchSalesOrderRequest request,
            PageableRequest pageableRequest
    ) {
        SearchSalesOrderRequest criteria = Optional.ofNullable(request).orElseGet(SearchSalesOrderRequest::new);
        if (pageableRequest.getSortBy() == null || pageableRequest.getSortDirection() == null) {
            pageableRequest.setSortBy("docDate");
            pageableRequest.setSortDirection(Sort.Direction.DESC);
        }

        Page<SalesOrderDto> page = salesOrderRepository
                .findAll(buildSearchCriteria(criteria), pageableRequest.build())
                .map(this::mapToDto);

        Pageable<SalesOrderDto> response = new Pageable<>();
        response.setRecords(page.getContent());
        response.setPagination(Pagination.build(page));
        return response;
    }

    @Transactional(readOnly = true)
    public byte[] exportSalesOrders(SearchSalesOrderRequest request) {
        SearchSalesOrderRequest criteria = Optional.ofNullable(request).orElseGet(SearchSalesOrderRequest::new);
        List<SalesOrderEntity> records = salesOrderRepository.findAll(
                buildSearchCriteria(criteria),
                Sort.by(Sort.Direction.DESC, "docDate", "salesOrderNo")
        );

        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Sales Orders");
            CellStyle headerStyle = workbook.createCellStyle();
            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerStyle.setFont(headerFont);
            CellStyle moneyStyle = workbook.createCellStyle();
            moneyStyle.setDataFormat(workbook.createDataFormat().getFormat("#,##0.00#####"));

            String[] headers = {
                    "เลขที่ใบยืนยันสั่งซื้อ", "วันที่เอกสาร", "วันที่หมดอายุ", "สถานะ", "เลขที่ใบเสนอราคา",
                    "รหัสลูกค้า", "ชื่อลูกค้า", "Customer Tier", "รหัสเซลล์", "ชื่อเซลล์", "การขนส่ง",
                    "สถานะจัดซื้อ", "สถานะชำระเงิน", "สกุลเงิน", "ยอดก่อนส่วนลด", "ส่วนลด", "ค่าขนส่ง",
                    "ภาษีมูลค่าเพิ่ม", "ยอดรวมสุทธิ", "ยอดเรียกเก็บ", "ยอดชำระแล้ว", "ยอดค้างชำระ",
                    "วันที่นัดชำระเงิน", "หมายเหตุ"
            };
            Row header = sheet.createRow(0);
            for (int column = 0; column < headers.length; column++) {
                Cell cell = header.createCell(column);
                cell.setCellValue(headers[column]);
                cell.setCellStyle(headerStyle);
            }

            int rowIndex = 1;
            for (SalesOrderEntity record : records) {
                Row row = sheet.createRow(rowIndex++);
                CustomerEntity customer = record.getCustomer();
                EmployeeEntity sales = record.getSales();
                String currentCustomerName = customer == null ? "" :
                        StringUtils.defaultIfBlank(customer.getCustomerName(), customer.getCompanyName());
                String salesName = sales == null ? "" : com.nutalig.utils.EmployeeDisplayNameUtil.format(sales);
                Object[] values = {
                        record.getSalesOrderNo(),
                        record.getDocDate() == null ? "" : record.getDocDate().format(DateUtil.DD_MM_YY),
                        record.getExpireDate() == null ? "" : record.getExpireDate().format(DateUtil.DD_MM_YY),
                        record.getStatus(), record.getQuotationNo(),
                        customer == null ? "" : customer.getId(),
                        StringUtils.defaultIfBlank(record.getCustomerNameSnapshot(), currentCustomerName),
                        customer == null || customer.getCustomerTier() == null ? "" : customer.getCustomerTier().getNameEn(),
                        sales == null ? "" : sales.getEmployeeId(), salesName, record.getShippingType(),
                        record.getProcurementStatus(), record.getPaymentStatus(), record.getCurrency()
                };
                int columnIndex = 0;
                for (Object value : values) {
                    row.createCell(columnIndex++).setCellValue(Objects.toString(value, ""));
                }
                BigDecimal[] amounts = {
                        record.getSubTotal(), record.getDiscount(), record.getFreight(), record.getVat(),
                        record.getGrandTotal(), record.getAmount(), record.getPaidTotal(), record.getOutstandingTotal()
                };
                for (BigDecimal amount : amounts) {
                    Cell cell = row.createCell(columnIndex++);
                    cell.setCellValue(ExcelUtil.toDoubleOrZero(amount));
                    cell.setCellStyle(moneyStyle);
                }
                row.createCell(columnIndex++).setCellValue(record.getPaymentScheduleDate() == null ? "" :
                        record.getPaymentScheduleDate().format(DateUtil.DD_MM_YY));
                row.createCell(columnIndex).setCellValue(StringUtils.defaultString(record.getRemark()));
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, records.size(), 0, headers.length - 1));
            for (int column = 0; column < headers.length; column++) {
                sheet.autoSizeColumn(column);
                sheet.setColumnWidth(column, Math.min(sheet.getColumnWidth(column) + 512, 60 * 256));
            }
            workbook.write(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot export sales order data", exception);
        }
    }

    @Transactional(readOnly = true)
    public DownloadDocumentDto getSalesOrderDocumentById(String salesOrderNo, DocumentRequest documentRequest) throws Exception {
        log.info("Get sales order by {}", salesOrderNo);

        SalesOrderEntity salesOrderEntity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales Order " + salesOrderNo + " not found."));

        String fileName = salesOrderEntity.getSalesOrderNo();
        byte[] termAndCondPages = (byte[]) reportService.getTermAndConditionDocument(
                buildTermAndConditionDocumentDto(
                        salesOrderEntity.getVat().compareTo(BigDecimal.ZERO) > 0,
                        salesOrderEntity.getSales(),
                        documentRequest.getLang()
                ),
                documentRequest.getFormat(),
                documentRequest.getLang()
        );
        if (documentRequest.getFormat().equals(ExportFileFormat.PDF)) {
            List<byte[]> pdfBytesList = new ArrayList<>();

            if (documentRequest.getIsOriginal()) {
                pdfBytesList.add((byte[]) reportService.getSalesOrderDocument(
                        buildSalesOrderDocumentDto(salesOrderEntity, Boolean.FALSE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                ));
                pdfBytesList.add(termAndCondPages);
            }
            if (documentRequest.getIsCopy()) {
                pdfBytesList.add((byte[]) reportService.getSalesOrderDocument(
                        buildSalesOrderDocumentDto(salesOrderEntity, Boolean.TRUE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                ));
                pdfBytesList.add(termAndCondPages);
            }

            byte[] mergedPdf = PdfMergeUtil.merge(pdfBytesList);
            return new DownloadDocumentDto(fileName, documentRequest.getFormat(), List.of(new DownloadDocumentDto.FileItem(fileName + "." + documentRequest.getFormat(), Base64.getEncoder().encodeToString(mergedPdf) , "application/pdf")));
        } else if (documentRequest.getFormat().equals(ExportFileFormat.JPG)) {
            List<byte[]> pages = new ArrayList<>();
            if (documentRequest.getIsOriginal()) {
                List<byte[]> originalPages = (List<byte[]>) reportService.getSalesOrderDocument(
                        buildSalesOrderDocumentDto(salesOrderEntity, Boolean.FALSE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                );
                pages.addAll(originalPages);
                pages.add(termAndCondPages);
            }
            if (documentRequest.getIsCopy()) {
                List<byte[]> copyPages = (List<byte[]>) reportService.getSalesOrderDocument(
                        buildSalesOrderDocumentDto(salesOrderEntity, Boolean.TRUE, documentRequest.getLang()),
                        documentRequest.getFormat(),
                        documentRequest.getLang()
                );
                pages.addAll(copyPages);
                pages.add(termAndCondPages);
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

    @Transactional
    public void createUrgentApprovalRequest(
            String salesOrderNo,
            RequestReadyPoApproveRequest request,
            String userId
    ) throws Exception {
        log.info("Create urgent approval request for sales order {} by {}", salesOrderNo, userId);

        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        String urgentRequestMessage = request == null ? null : request.getReason();
        if (StringUtils.isBlank(urgentRequestMessage)) {
            throw new InvalidRequestException("urgentRequestMessage is required.");
        }
        if (request == null || request.getPaymentScheduleDate() == null) {
            throw new InvalidRequestException("paymentScheduleDate is required.");
        }

        entity.setUrgentRequest(Boolean.TRUE);
        entity.setUrgentRequestReason(urgentRequestMessage.trim());
        entity.setUrgentRequestStatus(UrgentRequestStatus.PENDING_APPROVAL);
        entity.setUrgentRequestedBy(user.getDisplayName());
        entity.setUrgentRequestedDate(now);
        entity.setRequestPo(Boolean.TRUE);
        entity.setPaymentScheduleDate(request.getPaymentScheduleDate());
        entity.setUpdatedBy(user);
        entity.setUpdatedDate(now);

        salesOrderRepository.save(entity);

        approvalService.createUrgentReadyPoApprovalRequest(entity, request.getPaymentScheduleDate(), userId);

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                entity.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.REQUEST_APPROVAL,
                ActivitySource.API,
                "ขออนุมัติสร้างใบสั่งซื้อ",
                null
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto approveUrgentRequest(String id, String userId) throws DataNotFoundException, InvalidRequestException {
        validateSuperAdmin(userId);

        approvalService.approveLatestApprovalByEntity(ActivityEntityType.SALES_ORDER, id, userId);

        return getSalesOrderById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public SalesOrderDto rejectUrgentRequest(String id, RejectUrgentSalesOrderRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        validateSuperAdmin(userId);

        if (request == null || StringUtils.isBlank(request.getReason())) {
            throw new InvalidRequestException("reason is required.");
        }

        approvalService.rejectLatestApprovalByEntity(
                ActivityEntityType.SALES_ORDER,
                id,
                request.getReason().trim(),
                userId
        );
        return getSalesOrderById(id);
    }

    private SalesOrderDocumentDto buildSalesOrderDocumentDto(
            SalesOrderEntity salesOrderEntity,
            Boolean aFalse,
            TemplateLanguage language
    ) {
        SalesOrderDocumentDto dto = new SalesOrderDocumentDto();
        dto.setDocNo(salesOrderEntity.getSalesOrderNo());
        dto.setDocDate(salesOrderEntity.getDocDate().format(DateUtil.DD_MM_YY));
        dto.setQuotationNo(salesOrderEntity.getQuotationNo());
        dto.setIsCopy(aFalse);
        dto.setDiscount(salesOrderEntity.getDiscount());
        dto.setGrandTotal(salesOrderEntity.getGrandTotal());
        dto.setFreight(salesOrderEntity.getFreight());
        dto.setSubTotal(salesOrderEntity.getSubTotal());
        dto.setVat(salesOrderEntity.getVat());
        dto.setRemark(salesOrderEntity.getRemark());
        dto.setThaiBahtText(ThaiBahtText.convertBahtText(salesOrderEntity.getGrandTotal()));
        QuotationCustomerSnapshotDto customerSnapshot = toCustomerSnapshot(salesOrderEntity);
        dto.setCustName(customerSnapshot.getCustomerName());
        dto.setCustTaxId(customerSnapshot.getTaxId());
        dto.setCustAddress(customerSnapshot.getAddress());
        dto.setCustMobileNo(customerSnapshot.getContactNumber());
        dto.setSalesId(salesOrderEntity.getSales().getEmployeeId());
        dto.setSalesName(com.nutalig.utils.EmployeeDisplayNameUtil.format(salesOrderEntity.getSales()));
        dto.setSalesMobileNo(salesOrderEntity.getSales().getPhoneNumber());
        dto.setSalesNickname(salesOrderEntity.getSales().getNickName());
        dto.setCoSalesId(salesOrderEntity.getCoSalesId());
        dto.setShipping(salesOrderEntity.getShipping());

        if (salesOrderEntity.getVatRate().compareTo(BigDecimal.ZERO) == 0) {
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

        List<SalesOrderItemDocumentDto> itemDocuments = getItemDocumentDtos(salesOrderEntity);
        dto.setItems(itemDocuments);

        return dto;
    }

    private String buildFullAddress(CustomerAddressEntity address) {
        if (address == null) {
            return null;
        }

        boolean isBangkok = "กรุงเทพมหานคร".equals(address.getProvince());

        String subdistrictPrefix = isBangkok ? "แขวง" : "ตำบล";
        String districtPrefix = isBangkok ? "เขต" : "อำเภอ";

        StringBuilder sb = new StringBuilder();

        append(sb, address.getAddressLine1());
        append(sb, address.getAddressLine2());

        if (address.getSubdistrict() != null) {
            append(sb, subdistrictPrefix + address.getSubdistrict());
        }

        if (address.getDistrict() != null) {
            append(sb, districtPrefix + address.getDistrict());
        }

        if (address.getProvince() != null) {
            if (isBangkok) {
                append(sb, address.getProvince());
            } else {
                append(sb, "จังหวัด" + address.getProvince());
            }
        }

        append(sb, address.getPostcode());

        return sb.toString().trim();
    }

    private void applyCustomerSnapshot(SalesOrderEntity order, CustomerEntity customer,
                                       CustomerAddressEntity address, CustomerContactEntity contact,
                                       String requestedBranchCode, QuotationCustomerSnapshotDto supplied) {
        if (supplied != null) {
            order.setCustomerNameSnapshot(supplied.getCustomerName());
            order.setCustomerTaxIdSnapshot(supplied.getTaxId());
            order.setCustomerBranchCodeSnapshot(supplied.getBranchCode());
            order.setCustomerBranchNameSnapshot(supplied.getBranchName());
            order.setCustomerAddressSnapshot(supplied.getAddress());
            order.setCustomerContactSnapshot(supplied.getContactName());
            order.setCustomerPhoneSnapshot(supplied.getContactNumber());
            return;
        }
        CustomerBranchEntity branch = customer.getBranches().stream()
                .filter(value -> StringUtils.equals(value.getBranchCode(), requestedBranchCode)).findFirst()
                .orElseGet(() -> customer.getBranches().stream().filter(value -> Boolean.TRUE.equals(value.getIsDefault())).findFirst().orElse(null));
        order.setCustomerNameSnapshot(customer.getCustomerName());
        order.setCustomerTaxIdSnapshot(customer.getTaxId());
        order.setCustomerBranchCodeSnapshot(branch == null ? customer.getBranchNumber() : branch.getBranchCode());
        order.setCustomerBranchNameSnapshot(branch == null ? customer.getBranchName() : branch.getBranchName());
        order.setCustomerAddressSnapshot(buildFullAddress(address));
        order.setCustomerContactSnapshot(contact == null ? null : contact.getContactName());
        order.setCustomerPhoneSnapshot(contact == null ? null : contact.getContactNumber());
    }

    private QuotationCustomerSnapshotDto toCustomerSnapshot(SalesOrderEntity order) {
        QuotationCustomerSnapshotDto snapshot = new QuotationCustomerSnapshotDto();
        if (order.getCustomerNameSnapshot() != null) {
            snapshot.setCustomerName(order.getCustomerNameSnapshot()); snapshot.setTaxId(order.getCustomerTaxIdSnapshot());
            snapshot.setBranchCode(order.getCustomerBranchCodeSnapshot()); snapshot.setBranchName(order.getCustomerBranchNameSnapshot());
            snapshot.setAddress(order.getCustomerAddressSnapshot()); snapshot.setContactName(order.getCustomerContactSnapshot());
            snapshot.setContactNumber(order.getCustomerPhoneSnapshot()); return snapshot;
        }
        CustomerEntity customer = order.getCustomer();
        snapshot.setCustomerName(customer == null ? null : customer.getCustomerName()); snapshot.setTaxId(customer == null ? null : customer.getTaxId());
        snapshot.setBranchCode(customer == null ? null : customer.getBranchNumber()); snapshot.setBranchName(customer == null ? null : customer.getBranchName());
        snapshot.setAddress(buildFullAddress(order.getCustomerAddress()));
        snapshot.setContactName(order.getCustomerContact() == null ? null : order.getCustomerContact().getContactName());
        snapshot.setContactNumber(order.getCustomerContact() == null ? null : order.getCustomerContact().getContactNumber());
        return snapshot;
    }

    private void refreshCustomerOrderTotal(CustomerEntity customer) {
        if (customer == null || StringUtils.isBlank(customer.getId())) {
            return;
        }

        BigDecimal total = salesOrderRepository.sumGrandTotalByCustomerIdAndStatusNotIn(
                customer.getId(),
                EXCLUDED_CUSTOMER_ORDER_TOTAL_STATUSES
        );
        customer.setTotalSalesOrderAmount(defaultIfNull(total));
//        customerTierService.applyTier(customer);
        customerRepository.save(customer);
    }

    private void append(StringBuilder sb, String value) {
        if (value != null && !value.isBlank()) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(value.trim());
        }
    }

    private void validateCreateRequest(CreateSalesOrderRequest request) throws InvalidRequestException {
        if (request == null) {
            throw new InvalidRequestException("Request is required");
        }
        if (StringUtils.isBlank(request.getCustomerId())) {
            throw new InvalidRequestException("customerId is required");
        }
        if (StringUtils.isBlank(request.getSalesId())) {
            throw new InvalidRequestException("salesId is required");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new InvalidRequestException("items is required");
        }
        for (CreateSalesOrderDetailRequest item : request.getItems()) {
            if (item == null || StringUtils.isBlank(item.getSupplierId())) {
                throw new InvalidRequestException("items.supplierId is required");
            }
        }
    }

    private Specification<SalesOrderEntity> buildSearchCriteria(SearchSalesOrderRequest request) {
        return Specification.<SalesOrderEntity>where(null)
                .and(salesOrderNoEqual(request.getSalesOrderNo()))
                .and(customerIdEqual(request.getCustomerId()))
                .and(salesIdEqual(request.getSalesId()))
                .and(statusEqual(request.getStatus()))
                .and(statusIn(request.getStatuses()))
                .and(urgentRequestStatusEqual(request.getUrgentRequestStatus()))
                .and(statusIn(resolveSalesOrderStatusesForProcurementFilter(request.getProcurementStatus())))
                .and(shippingTypeContains(request.getShippingType()))
                .and(docDateBetween(request.getDocDateStart(), request.getDocDateEnd()))
                .and(keywordContains(request.getKeyword()));
    }

    private SalesOrderStatus resolveCreateStatus(SalesOrderStatus status) throws InvalidRequestException {
        if (status == null) {
            return SalesOrderStatus.CREATED;
        }
        if (status == SalesOrderStatus.DRAFT || status == SalesOrderStatus.CREATED) {
            return status;
        }
        throw new InvalidRequestException("status must be DRAFT or CREATED");
    }

    /** Transitional compatibility mapping while SalesOrderStatus becomes the source of truth. */
    private List<SalesOrderStatus> resolveSalesOrderStatusesForProcurementFilter(
            List<ProcurementStatus> procurementStatuses
    ) {
        if (procurementStatuses == null || procurementStatuses.isEmpty()) return null;
        EnumSet<SalesOrderStatus> statuses = EnumSet.noneOf(SalesOrderStatus.class);
        for (ProcurementStatus procurementStatus : procurementStatuses) {
            if (procurementStatus == null) continue;
            switch (procurementStatus) {
                case NOT_READY -> statuses.addAll(EnumSet.of(
                        SalesOrderStatus.DRAFT, SalesOrderStatus.CREATED, SalesOrderStatus.WAITING_PAYMENT));
                case READY_FOR_PO, READY_FOR_PO_OVERRIDE -> statuses.add(SalesOrderStatus.READY_FOR_PO);
                case PO_CREATED -> statuses.add(SalesOrderStatus.IN_PROGRESS);
            }
        }
        return statuses.isEmpty() ? null : new ArrayList<>(statuses);
    }

    private SalesOrderDetailEntity buildDetail(
            SalesOrderEntity salesOrder,
            CreateSalesOrderDetailRequest request,
            int lineNo
    ) throws DataNotFoundException {
        SupplierEntity supplier = supplierRepository.findById(request.getSupplierId())
                .orElseThrow(() -> new DataNotFoundException("Supplier " + request.getSupplierId() + " not found."));

        BigDecimal unitPrice = defaultIfNull(request.getUnitPrice());
        BigDecimal quantity = defaultIfNull(request.getQuantity());

        SalesOrderDetailEntity detail = new SalesOrderDetailEntity();
        detail.setSalesOrder(salesOrder);
        detail.setLineNo(lineNo);
        detail.setSupplier(supplier);
        detail.setName(request.getName());
        detail.setType(request.getType());
        detail.setCapacity(request.getCapacity());
        detail.setSize(request.getSize());
        detail.setSpec(request.getSpec());
        detail.setUnitPrice(unitPrice);
        detail.setQuantity(quantity);
        detail.setAmount(unitPrice.multiply(quantity).setScale(2, RoundingMode.HALF_UP));
        detail.setImageUrl(request.getImageUrl());
        detail.setRfqDetailId(request.getRfqDetailId());
        detail.setRfqTierId(request.getRfqTierId());
        detail.setRfqTierSplitId(request.getRfqTierSplitId());
        detail.setQuotationDetailId(request.getQuotationDetailId());
        detail.setShippingMethod(normalizeShippingType(request.getShippingMethod()));
        detail.setSupplierQuoteTierId(request.getSupplierQuoteTierId());
        applySupplierQuoteTierCost(detail);
        detail.setLineType(request.getLineType() == null
                ? com.nutalig.constant.OrderLineType.PRODUCT
                : request.getLineType());
        return detail;
    }

    private void replaceSalesOrderItems(SalesOrderEntity entity, List<UpdateSalesOrderDetailRequest> itemRequests)
            throws DataNotFoundException {
        Map<Long, SalesOrderDetailEntity> existingItemsById = new LinkedHashMap<>();
        for (SalesOrderDetailEntity item : Optional.ofNullable(entity.getItems()).orElseGet(Set::of)) {
            if (item.getId() != null) {
                existingItemsById.put(item.getId(), item);
            }
        }

        Set<Long> retainedItemIds = new LinkedHashSet<>();
        Set<SalesOrderDetailEntity> nextItems = new LinkedHashSet<>();
        int lineNo = 1;

        for (UpdateSalesOrderDetailRequest itemRequest : Optional.ofNullable(itemRequests).orElseGet(List::of)) {
            SupplierEntity supplier = resolveSupplier(itemRequest.getSupplierId());
            BigDecimal unitPrice = defaultIfNull(itemRequest.getUnitPrice());
            BigDecimal quantity = defaultIfNull(itemRequest.getQuantity());

            SalesOrderDetailEntity detail = itemRequest.getId() != null
                    ? existingItemsById.get(itemRequest.getId())
                    : null;

            if (detail == null) {
                detail = new SalesOrderDetailEntity();
                detail.setSalesOrder(entity);
            } else {
                retainedItemIds.add(detail.getId());
            }

            detail.setLineNo(lineNo++);
            detail.setSupplier(supplier);
            detail.setName(itemRequest.getName());
            detail.setType(itemRequest.getType());
            detail.setCapacity(itemRequest.getCapacity());
            detail.setSize(itemRequest.getSize());
            detail.setSpec(itemRequest.getSpec());
            detail.setUnitPrice(unitPrice);
            detail.setQuantity(quantity);
            detail.setAmount(unitPrice.multiply(quantity).setScale(2, RoundingMode.HALF_UP));
            detail.setImageUrl(itemRequest.getImageUrl());
            detail.setRfqDetailId(itemRequest.getRfqDetailId());
            detail.setRfqTierId(itemRequest.getRfqTierId());
            detail.setRfqTierSplitId(itemRequest.getRfqTierSplitId());
            detail.setQuotationDetailId(itemRequest.getQuotationDetailId());
            detail.setShippingMethod(normalizeShippingType(itemRequest.getShippingMethod()));
            detail.setSupplierQuoteTierId(itemRequest.getSupplierQuoteTierId());
            applySupplierQuoteTierCost(detail);
            detail.setLineType(itemRequest.getLineType() == null
                    ? com.nutalig.constant.OrderLineType.PRODUCT
                    : itemRequest.getLineType());

            nextItems.add(detail);
        }

    }

    private void applySupplierQuoteTierCost(
            SalesOrderDetailEntity detail
    ) throws DataNotFoundException {
        if (detail.getSupplierQuoteTierId() == null) {
            detail.setSupplierCurrency(null);
            detail.setSupplierUnitPrice(null);
            detail.setSupplierShippingCost(null);
            detail.setSupplierTotalUnitCost(null);
            return;
        }

        RfqSupplierQuoteTierEntity tier = supplierQuoteTierRepository.findById(detail.getSupplierQuoteTierId()).orElse(null);
        if (tier == null) {
            detail.setSupplierQuoteTierId(null);
            detail.setSupplierCurrency(null);
            detail.setSupplierUnitPrice(null);
            detail.setSupplierShippingCost(null);
            detail.setSupplierTotalUnitCost(null);
            return;
        }
        BigDecimal shippingCost = defaultIfNull(tier.getShippingCost());
        detail.setSupplierCurrency(tier.getCurrency());
        detail.setSupplierUnitPrice(tier.getProductPrice());
        detail.setSupplierShippingCost(shippingCost);
        detail.setSupplierTotalUnitCost(tier.getProductPrice().add(shippingCost));
    }

    private List<UpdateSalesOrderDetailRequest> toUpdateItemRequests(Set<SalesOrderDetailEntity> items) {
        List<UpdateSalesOrderDetailRequest> requests = new ArrayList<>();
        for (SalesOrderDetailEntity item : items) {
            UpdateSalesOrderDetailRequest request = new UpdateSalesOrderDetailRequest();
            request.setId(item.getId());
            request.setSupplierId(item.getSupplier() != null ? item.getSupplier().getId() : null);
            request.setName(item.getName());
            request.setType(item.getType());
            request.setCapacity(item.getCapacity());
            request.setSize(item.getSize());
            request.setSpec(item.getSpec());
            request.setUnitPrice(item.getUnitPrice());
            request.setQuantity(item.getQuantity());
            request.setImageUrl(item.getImageUrl());
            request.setRfqDetailId(item.getRfqDetailId());
            request.setRfqTierId(item.getRfqTierId());
            request.setRfqTierSplitId(item.getRfqTierSplitId());
            request.setQuotationDetailId(item.getQuotationDetailId());
            request.setShippingMethod(item.getShippingMethod());
            request.setSupplierQuoteTierId(item.getSupplierQuoteTierId());
            request.setLineType(item.getLineType());
            requests.add(request);
        }
        return requests;
    }

    private SalesOrderSummary calculate(
            List<CreateSalesOrderDetailRequest> items,
            BigDecimal requestDiscount,
            Boolean isVat) {
        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal productSubTotal = BigDecimal.ZERO;
        BigDecimal totalFreight = BigDecimal.ZERO;
        for (CreateSalesOrderDetailRequest item : Optional.ofNullable(items).orElseGet(List::of)) {
            BigDecimal lineTotal = defaultIfNull(item.getUnitPrice())
                    .multiply(defaultIfNull(item.getQuantity()));
            subTotal = subTotal.add(lineTotal);
            if (item.getLineType() == null || OrderLineType.PRODUCT.equals(item.getLineType())) {
                BigDecimal productPrice = lineTotal;
                BigDecimal shippingCost = BigDecimal.ZERO;
                if (item.getRfqTierId() != null) {
                    RfqTierEntity tier = requestPriceTierRepository.findById(item.getRfqTierId())
                            .orElse(null);
                    if (tier != null) {
//                        productPrice = defaultIfNull(tier.getProductPrice());
                        productPrice = defaultIfNull(item.getUnitPrice()).subtract(defaultIfNull(tier.getShippingCost()));
                        shippingCost = defaultIfNull(tier.getShippingCost());
                    }
                }
                productSubTotal = productSubTotal.add(productPrice.multiply(defaultIfNull(item.getQuantity())));
                totalFreight = totalFreight.add(shippingCost.multiply(defaultIfNull(item.getQuantity())));
            }
        }

        BigDecimal discount = defaultIfNull(requestDiscount);
        BigDecimal taxableAmount = subTotal.subtract(discount);
        if (taxableAmount.compareTo(BigDecimal.ZERO) < 0) {
            taxableAmount = BigDecimal.ZERO;
        }

        BigDecimal vat = BigDecimal.ZERO;
        if (Boolean.TRUE.equals(isVat)) {
            vat = taxableAmount.multiply(VAT_RATE).setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal grandTotal = taxableAmount.add(vat).setScale(2, RoundingMode.HALF_UP);
        return new SalesOrderSummary(
                subTotal.setScale(2, RoundingMode.HALF_UP),
                productSubTotal.setScale(2, RoundingMode.HALF_UP),
                totalFreight.setScale(2, RoundingMode.HALF_UP),
                vat,
                grandTotal
        );
    }

    private SalesOrderSummary calculateForUpdate(
            List<UpdateSalesOrderDetailRequest> items,
            BigDecimal requestDiscount,
            BigDecimal requestFreight,
            Boolean isVat
    ) {
        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal productSubTotal = BigDecimal.ZERO;
        for (UpdateSalesOrderDetailRequest item : Optional.ofNullable(items).orElseGet(List::of)) {
            BigDecimal lineTotal = defaultIfNull(item.getUnitPrice())
                    .multiply(defaultIfNull(item.getQuantity()));
            subTotal = subTotal.add(lineTotal);
            if (item.getLineType() == null || OrderLineType.PRODUCT.equals(item.getLineType())) {
                productSubTotal = productSubTotal.add(lineTotal);
            }
        }

        BigDecimal discount = defaultIfNull(requestDiscount);
        BigDecimal freight = defaultIfNull(requestFreight);
        BigDecimal taxableAmount = subTotal.subtract(discount);
        if (taxableAmount.compareTo(BigDecimal.ZERO) < 0) {
            taxableAmount = BigDecimal.ZERO;
        }

        BigDecimal vat = BigDecimal.ZERO;
        if (Boolean.TRUE.equals(isVat)) {
            vat = taxableAmount.multiply(VAT_RATE).setScale(2, RoundingMode.HALF_UP);
        }

        BigDecimal grandTotal = taxableAmount.add(vat).add(freight).setScale(2, RoundingMode.HALF_UP);
        return new SalesOrderSummary(
                subTotal.setScale(2, RoundingMode.HALF_UP),
                productSubTotal.setScale(2, RoundingMode.HALF_UP),
                freight.setScale(2, RoundingMode.HALF_UP),
                vat,
                grandTotal
        );
    }

    private void linkRfq(String rfqId, String salesOrderNo, String userId, ZonedDateTime updatedDate)
            throws DataNotFoundException, InvalidRequestException {
        if (StringUtils.isBlank(rfqId)) {
            return;
        }

        RfqHeaderEntity rfq = requestPriceHeaderRepository.findById(rfqId)
                .orElseThrow(() -> new DataNotFoundException("RFQ " + rfqId + " not found."));
        if (StringUtils.isNotBlank(rfq.getSaleOrderId()) && !salesOrderNo.equals(rfq.getSaleOrderId())) {
            throw new InvalidRequestException("RFQ " + rfqId + " already linked to sale order " + rfq.getSaleOrderId());
        }

        rfq.setSaleOrderId(salesOrderNo);
        rfq.setUpdatedBy(userId);
        rfq.setUpdatedDate(updatedDate);
        requestPriceHeaderRepository.save(rfq);
    }

    private void recordCreateSalesOrderActivity(SalesOrderEntity entity, CreateSalesOrderRequest request, String userId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("rfqId", request.getRfqId());
        detail.put("status", entity.getStatus());
        detail.put("customerId", entity.getCustomer() != null ? entity.getCustomer().getId() : null);
        detail.put("salesId", entity.getSales() != null ? entity.getSales().getEmployeeId() : null);
        detail.put("shippingType", entity.getShippingType());
        detail.put("coSaleCommission", entity.getCoSaleCommission());
        detail.put("requestCoa", entity.getRequestCoa());
        detail.put("requestPo", entity.getRequestPo());
        detail.put("procurementStatus", entity.getProcurementStatus());
        detail.put("paymentStatus", entity.getPaymentStatus());
        detail.put("paidTotal", entity.getPaidTotal());
        detail.put("outstandingTotal", entity.getOutstandingTotal());
        detail.put("itemCount", entity.getItems() != null ? entity.getItems().size() : 0);
        detail.put("attachmentCount", entity.getAttachments() != null ? entity.getAttachments().size() : 0);
        detail.put("subTotal", entity.getSubTotal());
        detail.put("vat", entity.getVat());
        detail.put("grandTotal", entity.getGrandTotal());

        String summary = SalesOrderStatus.DRAFT.equals(entity.getStatus()) ? "บันทึกฉบับร่าง Sales Order เลขที่ " + entity.getSalesOrderNo() : "สร้าง Sales Order เลขที่ " + entity.getSalesOrderNo();

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                entity.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.CREATE,
                ActivitySource.API,
                summary,
                detail
        );
    }

    private void sendDraftSalesOrderNotification(SalesOrderEntity entity, String userId) {
        try {
            List<UserEntity> salesAdminUsers = userRepository.findByRoleIn(List.of("ADMIN")).stream()
                    .filter(user -> Status.ACTIVE.equals(user.getStatus()))
                    .filter(user -> StringUtils.isNotBlank(user.getLineUserId()))
                    .filter(user -> user.getEmployeeEntity() != null
                            && user.getEmployeeEntity().getPosition() != null
                            && user.getEmployeeEntity().getPosition().getId() != null
                            && SALES_ADMIN_POSITION_CODE.equals(user.getEmployeeEntity().getPosition().getId().getCode()))
                    .toList();

            if (salesAdminUsers.isEmpty()) {
                log.warn("No active SALES_ADMIN users with LINE binding found for sales order {}", entity.getSalesOrderNo());
                return;
            }

            UserEntity recipient = userRepository.findById(userId).orElse(null);

            String message = String.format(
                    "มีคำขอออกใบยืนยันสั่งซื้อเลขที่ %s จากผู้ใช้ %s",
                    StringUtils.defaultString(entity.getSalesOrderNo(), "-"),
                    recipient == null ? userId : recipient.getDisplayName()
            );

            for (UserEntity salesAdminUser : salesAdminUsers) {
                try {
                    lineMessageService.sendTextMessageToLineUser(salesAdminUser.getLineUserId(), message);
                } catch (Exception exception) {
                    log.warn(
                            "Cannot send draft sales order notification to sales admin {}",
                            salesAdminUser.getId(),
                            exception
                    );
                }
            }
        } catch (Exception exception) {
            log.warn("Cannot send draft sales order notification for sales order {}", entity.getSalesOrderNo(), exception);
        }
    }

    private void recordUpdateSalesOrderActivity(
            SalesOrderEntity entity,
            UpdateSalesOrderRequest request,
            String userId,
            Integer oldRevNo,
            Map<String, Object> before
    ) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("before", before);
        detail.put("after", buildSalesOrderSnapshot(entity));
        detail.put("oldRevNo", oldRevNo);
        detail.put("newRevNo", entity.getRevNo());
        detail.put("itemsUpdated", request.getItems() != null);

        activityHistoryService.record(
                ActivityEntityType.SALES_ORDER,
                entity.getSalesOrderNo(),
                userId,
                ActivityActorType.USER,
                ActivityAction.UPDATE,
                ActivitySource.API,
                "แก้ไข Sales Order เลขที่ " + entity.getSalesOrderNo(),
                detail
        );
    }

    private Map<String, Object> buildSalesOrderSnapshot(SalesOrderEntity entity) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("salesOrderNo", entity.getSalesOrderNo());
        detail.put("docDate", entity.getDocDate());
        detail.put("expireDate", entity.getExpireDate());
        detail.put("status", entity.getStatus());
        detail.put("customerId", entity.getCustomer() != null ? entity.getCustomer().getId() : null);
        detail.put("salesId", entity.getSales() != null ? entity.getSales().getEmployeeId() : null);
        detail.put("coSaleId", entity.getCoSalesId());
        detail.put("discount", entity.getDiscount());
        detail.put("freight", entity.getFreight());
        detail.put("coSaleCommission", entity.getCoSaleCommission());
        detail.put("shippingType", entity.getShippingType());
        detail.put("requestCoa", entity.getRequestCoa());
        detail.put("requestPo", entity.getRequestPo());
        detail.put("paymentScheduleDate", entity.getPaymentScheduleDate());
        detail.put("procurementStatus", entity.getProcurementStatus());
        detail.put("paymentStatus", entity.getPaymentStatus());
        detail.put("paidTotal", entity.getPaidTotal());
        detail.put("outstandingTotal", entity.getOutstandingTotal());
        detail.put("vatRate", entity.getVatRate());
        detail.put("remark", entity.getRemark());
        detail.put("cancelReason", entity.getCancelReason());
        detail.put("subTotal", entity.getSubTotal());
        detail.put("vat", entity.getVat());
        detail.put("grandTotal", entity.getGrandTotal());
        detail.put("itemCount", entity.getItems() != null ? entity.getItems().size() : 0);
        detail.put("attachmentCount", entity.getAttachments() != null ? entity.getAttachments().size() : 0);
        return detail;
    }

    private void attachFiles(
            SalesOrderEntity entity,
            List<MultipartFile> attachments,
            UserEntity user,
            ZonedDateTime now
    ) throws Exception {
        int nextSortOrder = entity.getAttachments().stream()
                .filter(attachment -> Boolean.TRUE.equals(attachment.getActive()))
                .map(SalesOrderAttachmentEntity::getSortOrder)
                .filter(Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0) + 1;

        for (MultipartFile attachment : attachments) {
            if (attachment == null || attachment.isEmpty()) {
                continue;
            }

            UploadFileResponse upload = fileStorageService.uploadFile(attachment);
            SalesOrderAttachmentEntity attachmentEntity = new SalesOrderAttachmentEntity();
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

    private String generateSalesOrderNo() {
        return generatedIdSequenceService.getNextIdWithMonth(SALES_ORDER_PREFIX, 4);
    }

    private CustomerEntity resolveCustomer(String input) throws DataNotFoundException {
        return customerRepository.findById(input)
                .orElseThrow(() -> new DataNotFoundException("Customer " + input + " not found."));
    }

    private CustomerAddressEntity resolveCustomerAddress(CustomerEntity customer, String customerAddressId)
            throws DataNotFoundException {
        return customer.getAddresses().stream()
                .filter(address -> StringUtils.isBlank(customerAddressId)
                ? Boolean.TRUE.equals(address.getIsDefault())
                        : customerAddressId.equals(address.getId().toString()))
                .findFirst()
                // Customer data on a sales order is stored as a snapshot.  An address is
                // therefore optional when the snapshot is entered manually.
                .orElse(null);
    }

    private CustomerContactEntity resolveCustomerContact(CustomerEntity customer, String customerContactId)
            throws DataNotFoundException {
        return customer.getContacts().stream()
                .filter(contact -> StringUtils.isBlank(customerContactId)
                ? Boolean.TRUE.equals(contact.getIsDefault())
                        : customerContactId.equals(contact.getId().toString()))
                .findFirst()
                // Customer data on a sales order is stored as a snapshot.  A contact is
                // therefore optional when the snapshot is entered manually.
                .orElse(null);
    }

    private EmployeeEntity resolveSales(String input) throws DataNotFoundException {
        return employeeRepository.findById(input)
                .orElseThrow(() -> new DataNotFoundException("Internal sale " + input + " not found."));
    }

    private SupplierEntity resolveSupplier(String input) throws DataNotFoundException {
        if (StringUtils.isBlank(input)) {
            throw new DataNotFoundException("Supplier is required.");
        }

        return supplierRepository.findById(input)
                .orElseThrow(() -> new DataNotFoundException("Supplier " + input + " not found."));
    }

    private String normalizeShippingType(String shippingType) {
        return StringUtils.isBlank(shippingType) ? null : shippingType.trim().toUpperCase(Locale.ROOT);
    }

    private BigDecimal defaultIfNull(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private Integer defaultRevNo(Integer value) {
        return value == null ? 0 : value;
    }

    @Transactional(rollbackFor = Exception.class)
    public void recalculatePaymentSummary(String salesOrderNo) throws DataNotFoundException {
        if (StringUtils.isBlank(salesOrderNo)) {
            return;
        }

        SalesOrderEntity entity = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found."));

        BigDecimal approvedPaymentTotal = defaultIfNull(
                invoiceRepository.sumApprovedPaymentAmountBySalesOrderNo(salesOrderNo)
        ).setScale(2, RoundingMode.HALF_UP);
        BigDecimal grandTotal = defaultIfNull(entity.getGrandTotal()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal outstandingTotal = grandTotal.subtract(approvedPaymentTotal);
        if (outstandingTotal.compareTo(BigDecimal.ZERO) < 0) {
            outstandingTotal = BigDecimal.ZERO;
        }

        SalesOrderPaymentStatus paymentStatus;
        if (grandTotal.compareTo(BigDecimal.ZERO) <= 0) {
            paymentStatus = SalesOrderPaymentStatus.PAID;
        } else if (approvedPaymentTotal.compareTo(BigDecimal.ZERO) <= 0) {
            paymentStatus = SalesOrderPaymentStatus.UNPAID;
        } else if (approvedPaymentTotal.compareTo(grandTotal) < 0) {
            paymentStatus = SalesOrderPaymentStatus.PARTIALLY_PAID;
        } else if (approvedPaymentTotal.compareTo(grandTotal) == 0) {
            paymentStatus = SalesOrderPaymentStatus.PAID;
        } else {
            paymentStatus = SalesOrderPaymentStatus.OVERPAID;
        }

        entity.setPaymentStatus(paymentStatus);
        entity.setPaidTotal(approvedPaymentTotal);
        entity.setOutstandingTotal(outstandingTotal);
        salesOrderRepository.save(entity);
    }

    private SalesOrderDto mapToDto(SalesOrderEntity entity) {
        SalesOrderDto dto = new SalesOrderDto();
        dto.setSalesOrderNo(entity.getSalesOrderNo());
        dto.setDocDate(entity.getDocDate() != null ? entity.getDocDate().format(DateUtil.DD_MM_YY) : null);
        dto.setExpireDate(entity.getExpireDate() != null ? entity.getExpireDate().format(DateUtil.DD_MM_YY) : null);
        dto.setDeliveryDate(entity.getDeliveryDate() != null ? entity.getDeliveryDate().format(DateUtil.DD_MM_YY) : null);
        dto.setStatus(entity.getStatus());
        dto.setStatusProfile(DocumentStatusResolver.resolveSalesOrder(entity.getStatus()));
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
        dto.setVat(entity.getVat());
        dto.setGrandTotal(entity.getGrandTotal());
        dto.setAmount(entity.getAmount());
        dto.setPaymentStatus(entity.getPaymentStatus());
        dto.setPaidTotal(entity.getPaidTotal());
        dto.setShipping(entity.getShipping());
        dto.setOutstandingTotal(entity.getOutstandingTotal());
        if (entity.getCommission() != null) {
            dto.setCommission(entity.getCommission());
        } else {
            BigDecimal fallbackCommission = entity.getItems().stream()
                    .findFirst()
                    .map(SalesOrderDetailEntity::getRfqTierId)
                    .flatMap(requestPriceTierRepository::findById)
                    .map(RfqTierEntity::getCommission)
                    .orElse(null);
            dto.setCommission(fallbackCommission);
        }
        dto.setCoSaleCommission(entity.getCoSaleCommission());
        dto.setProcurementStatus(deriveLegacyProcurementStatus(entity));
        dto.setShippingType(entity.getShippingType());
        dto.setRequestCoa(Boolean.TRUE.equals(entity.getRequestCoa()));
        dto.setRequestPo(Boolean.TRUE.equals(entity.getRequestPo()));
        dto.setPaymentScheduleDate(entity.getPaymentScheduleDate() == null ? null : entity.getPaymentScheduleDate().toString());
        dto.setPaymentTerm(systemConfigMapper.toDto(entity.getPaymentTerm()));
        dto.setPaymentPlanType(entity.getPaymentPlanType());
        dto.setUrgentRequest(Boolean.TRUE.equals(entity.getUrgentRequest()));
        dto.setUrgentRequestReason(entity.getUrgentRequestReason());
        dto.setUrgentRequestStatus(entity.getUrgentRequestStatus());
        dto.setUrgentRequestedBy(entity.getUrgentRequestedBy());
        dto.setUrgentRequestedDate(entity.getUrgentRequestedDate());
        dto.setUrgentApprovedBy(entity.getUrgentApprovedBy());
        dto.setUrgentApprovedDate(entity.getUrgentApprovedDate());
        dto.setUrgentRejectedBy(entity.getUrgentRejectedBy());
        dto.setUrgentRejectedDate(entity.getUrgentRejectedDate());
        dto.setUrgentRejectReason(entity.getUrgentRejectReason());
        dto.setVatRate(entity.getVatRate());
        dto.setRemark(entity.getRemark());
        dto.setCancelReason(entity.getCancelReason());
        dto.setRfqId(resolveRfq(entity.getSalesOrderNo()));
        dto.setCreatedBy(userMapper.toDto(entity.getCreatedBy()));
        dto.setUpdatedBy(userMapper.toDto(entity.getUpdatedBy()));
        dto.setRevNo(entity.getRevNo());
        dto.setQuotationNo(entity.getQuotationNo());
        dto.setCustomerPurchaseOrderNo(entity.getCustomerPurchaseOrderNo());

        List<SalesOrderAttachmentDto> attachments = new ArrayList<>();
        for (SalesOrderAttachmentEntity attachment : entity.getAttachments()) {
            if (!Boolean.TRUE.equals(attachment.getActive())) {
                continue;
            }
            SalesOrderAttachmentDto attachmentDto = new SalesOrderAttachmentDto();
            attachmentDto.setId(attachment.getId());
            attachmentDto.setSalesOrderNo(entity.getSalesOrderNo());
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
                                .map(SalesOrderDetailEntity::getRfqDetailId)
                                .filter(Objects::nonNull)
                                .collect(java.util.stream.Collectors.toSet())
                ).stream()
                .filter(rfqDetail -> rfqDetail.getRequestPriceHeader() != null)
                .collect(java.util.stream.Collectors.toMap(
                        RfqDetailEntity::getId,
                        rfqDetail -> rfqDetail.getRequestPriceHeader().getId()
                ));

        Map<Long, String> resolvedShippingMethods = salesOrderItemShippingService.resolveShippingMethods(entity.getItems());
        Map<Long, Long> splitSupplierQuoteTierIdBySplitId = requestPriceTierSplitRepository.findAllById(
                        entity.getItems().stream()
                                .map(SalesOrderDetailEntity::getRfqTierSplitId)
                                .filter(Objects::nonNull)
                                .collect(java.util.stream.Collectors.toSet())
                ).stream()
                .filter(split -> split.getSupplierQuoteTierId() != null)
                .collect(java.util.stream.Collectors.toMap(
                        RfqTierSplitEntity::getId,
                        RfqTierSplitEntity::getSupplierQuoteTierId
                ));
        List<SalesOrderDetailDto> items = new ArrayList<>();
        for (SalesOrderDetailEntity detail : entity.getItems()) {
            SalesOrderDetailDto item = new SalesOrderDetailDto();
            item.setId(detail.getId());
            item.setLineNo(detail.getLineNo());
            item.setSupplier(supplierMapper.toDto(detail.getSupplier()));
            item.setName(detail.getName());
            item.setType(detail.getType());
            item.setCapacity(detail.getCapacity());
            item.setSize(detail.getSize());
            item.setSpec(detail.getSpec());
            item.setUnitPrice(detail.getUnitPrice());
            item.setQuantity(detail.getQuantity());
            item.setAmount(detail.getAmount());
            item.setImageUrl(detail.getImageUrl());
            item.setRfqId(rfqIdByDetailId.get(detail.getRfqDetailId()));
            item.setRfqDetailId(detail.getRfqDetailId());
            item.setRfqTierId(detail.getRfqTierId());
            item.setRfqTierSplitId(detail.getRfqTierSplitId());
            item.setQuotationDetailId(detail.getQuotationDetailId());
            item.setShippingMethod(detail.getShippingMethod());
            item.setResolvedShippingMethod(resolvedShippingMethods.get(detail.getId()));
            item.setSupplierCurrency(detail.getSupplierCurrency());
            item.setSupplierUnitPrice(detail.getSupplierUnitPrice());
            item.setSupplierShippingCost(detail.getSupplierShippingCost());
            item.setSupplierTotalUnitCost(detail.getSupplierTotalUnitCost());
            item.setSupplierQuoteTierId(
                    splitSupplierQuoteTierIdBySplitId.getOrDefault(
                            detail.getRfqTierSplitId(), detail.getSupplierQuoteTierId()
                    )
            );
            item.setLineType(detail.getLineType());
            items.add(item);
        }
        dto.setItems(items);
        return dto;
    }

    /** Keeps the deprecated response field compatible while callers migrate to status. */
    private ProcurementStatus deriveLegacyProcurementStatus(SalesOrderEntity entity) {
        if (entity == null || entity.getStatus() == null) return null;
        return switch (entity.getStatus()) {
            case READY_FOR_PO -> Boolean.TRUE.equals(entity.getUrgentRequest())
                    && entity.getUrgentRequestStatus() == UrgentRequestStatus.APPROVED
                    ? ProcurementStatus.READY_FOR_PO_OVERRIDE
                    : ProcurementStatus.READY_FOR_PO;
            case IN_PROGRESS -> ProcurementStatus.PO_CREATED;
            case DRAFT, CREATED, WAITING_PAYMENT, COMPLETED, REJECTED, CANCELLED -> ProcurementStatus.NOT_READY;
        };
    }

    private SystemConfigEntity resolveCustomerPaymentTerm(String code) throws InvalidRequestException {
        String normalized = StringUtils.trimToNull(code);
        if (normalized == null) {
            throw new InvalidRequestException("Customer payment term is required.");
        }
        SystemConfigEntity config = systemConfigService.getConfigEntity(SystemConstant.CUSTOMER_PAYMENT_TERM, normalized);
        if (config == null) {
            throw new InvalidRequestException("Customer payment term " + normalized + " not found.");
        }
        return config;
    }

    private void validateSuperAdmin(String userId) throws DataNotFoundException, InvalidRequestException {
        UserEntity user = userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
        String roleCode = user.getUserRoleEntity() != null ? user.getUserRoleEntity().getRoleCode() : null;
        if (!StringUtils.equals(roleCode, "SUPER_ADMIN")) {
            throw new InvalidRequestException("Only SUPER_ADMIN can approve or reject urgent sales order.");
        }
    }

    @NotNull
    private List<SalesOrderItemDocumentDto> getItemDocumentDtos(SalesOrderEntity salesOrderEntity) {
        List<SalesOrderItemDocumentDto> itemDocuments = new ArrayList<>();
        for (SalesOrderDetailEntity detail : salesOrderEntity.getItems()) {
            SalesOrderItemDocumentDto item = new SalesOrderItemDocumentDto();

            if (StringUtils.isNotEmpty(detail.getImageUrl())) {
                item.setImage(loadImageAsInputStream(detail.getImageUrl()));
            }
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
        SystemConfigEntity rowCount = systemConfigService.getConfigEntity(REPORT_ROW, "SO");
        int row = rowCount != null ? Integer.valueOf(rowCount.getNameTh()) : 4;
        while (itemDocuments.size() < row) {
            itemDocuments.add(new SalesOrderItemDocumentDto());
        }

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

    private String resolveRfq(String salesOrderNo) {
        return requestPriceHeaderRepository.findFirstBySaleOrderId(salesOrderNo)
                .map(RfqHeaderEntity::getId)
                .orElse(null);
    }

    private TermAndConditionDocumentDto buildTermAndConditionDocumentDto(
            Boolean isVat,
            EmployeeEntity sales,
            TemplateLanguage language
    ) {
        TermAndConditionDocumentDto dto = new TermAndConditionDocumentDto();
        dto.setSalesName(com.nutalig.utils.EmployeeDisplayNameUtil.format(sales));
        if (!isVat) {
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
        return dto;
    }
}
