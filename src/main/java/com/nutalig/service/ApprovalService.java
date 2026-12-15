package com.nutalig.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.config.LineConfiguration;
import com.nutalig.constant.*;
import com.nutalig.controller.approval.response.ApprovalRejectTokenResolveResponse;
import com.nutalig.dto.ApprovalRequestAuditLogDto;
import com.nutalig.dto.ApprovalRequestDto;
import com.nutalig.dto.ApprovalRequestStepDto;
import com.nutalig.entity.*;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.ApprovalRequestAuditLogRepository;
import com.nutalig.repository.ApprovalRequestRepository;
import com.nutalig.repository.ApprovalRequestStepRepository;
import com.nutalig.repository.UserRepository;
import com.nutalig.security.JwtUtil;
import com.nutalig.utils.DateUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ApprovalService {

    private static final List<String> SUPER_ADMIN_APPROVER_ROLES = List.of(RoleCode.SUPER_ADMIN.name());
    private static final List<String> RFQ_CUSTOMER_TRANSFER_APPROVER_ROLES = List.of(
            RoleCode.SALES_MANAGER.name(), RoleCode.ADMIN.name(), RoleCode.SUPER_ADMIN.name()
    );
    private static final String URGENT_RFQ_TEMPLATE_CODE = "urgent-rfq-approval";
    private static final String URGENT_READY_PO_TEMPLATE_CODE = "urgent-ready-po-approval";
    private static final String INVOICE_PAYMENT_TERM_TEMPLATE_CODE = "invoice-change-payment-term-approval";
    private static final String RFQ_CUSTOMER_TRANSFER_TEMPLATE_CODE = "rfq-transfer-customer";
    private static final String PURCHASE_ORDER_PROOF_TEMPLATE_CODE = "purchase-order-proof";
    private static final List<String> PURCHASE_ORDER_PROOF_OVERRIDE_ROLES = List.of(
            RoleCode.SALES_MANAGER.name(), RoleCode.SUPER_ADMIN.name()
    );
    private static final String CLAIM_STEP_ID = "stepId";
    private static final String CLAIM_ACTION = "action";
    private static final String CLAIM_SOURCE = "source";
    private static final String ACTION_APPROVE = "approve";
    private static final String ACTION_REJECT = "reject";
    private static final String ACTION_REJECT_FORM = "reject-form";
    private static final String SOURCE_LINE = "line";
    private static final String SOURCE_WEB = "web";

    private final ApprovalRequestRepository approvalRequestRepository;
    private final ApprovalRequestStepRepository approvalRequestStepRepository;
    private final ApprovalRequestAuditLogRepository approvalRequestAuditLogRepository;
    private final UserRepository userRepository;
    private final GeneratedIdSequenceService generatedIdSequenceService;
    private final ObjectMapper objectMapper;
    private final LineMessageService lineMessageService;
    private final ApprovalTemplateService approvalTemplateService;
    private final ApprovalBusinessService approvalBusinessService;
    private final UserTodoService userTodoService;
    private final UserProfileService userProfileService;
    private final ActivityHistoryService activityHistoryService;
    private final LineConfiguration lineConfiguration;
    private final PlatformTransactionManager transactionManager;

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto createUrgentRfqApprovalRequest(
            RfqHeaderEntity rfqEntity,
            String requestReason,
            String userId
    ) throws Exception {
        if (rfqEntity == null) {
            throw new InvalidRequestException("RFQ is required.");
        }

        List<UserEntity> approvers = findApproversByRoles(SUPER_ADMIN_APPROVER_ROLES);
        if (approvers.isEmpty()) {
            throw new InvalidRequestException("No SUPER_ADMIN approver is available.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        String actor = userProfileService.getNameFromId(userId);

        ApprovalRequestEntity request = new ApprovalRequestEntity();
        request.setRequestNo(generateApprovalRequestNo());
        request.setEntityType(ActivityEntityType.RFQ);
        request.setReferenceId(rfqEntity.getId());
        request.setRequestType(ApprovalRequestType.URGENT_RFQ);
        request.setTemplateCode(URGENT_RFQ_TEMPLATE_CODE);
        request.setTitle("อนุมัติคำขอราคาเร่งด่วน " + rfqEntity.getId());
        request.setStatus(ApprovalRequestStatus.PENDING);
        request.setCurrentStepNo(1);
        request.setRequestedBy(actor);
        request.setRequestedDate(now);
        request.setRequestReason(StringUtils.trimToNull(requestReason));
        request.setCreatedBy(userId);
        request.setUpdatedBy(userId);
        request.setPayloadJson(objectMapper.writeValueAsString(
                buildUrgentRfqPayload(rfqEntity, actor, request.getRequestReason(), request.getRequestedDate())
        ));

        ApprovalRequestStepEntity step = new ApprovalRequestStepEntity();
        step.setStepNo(1);
        step.setApproverRoleCode(RoleCode.SUPER_ADMIN.name());
        step.setApproverRoleCodes(SUPER_ADMIN_APPROVER_ROLES);
        step.setStatus(ApprovalStepStatus.PENDING);
        step.setCreatedBy(userId);
        step.setUpdatedBy(userId);
        request.addStep(step);

        request = approvalRequestRepository.save(request);

        recordAudit(
                request,
                step,
                ApprovalAuditEventType.REQUEST_CREATED,
                getUserOrNull(userId),
                null,
                ApprovalSource.SYSTEM,
                "สร้าง approval request สำหรับคำขอราคาเร่งด่วน " + rfqEntity.getId(),
                buildAuditDetail(Map.of(
                        "entityType", request.getEntityType(),
                        "referenceId", request.getReferenceId(),
                        "requestType", request.getRequestType(),
                        "templateCode", request.getTemplateCode()
                )),
                userId
        );
        recordAudit(
                request,
                step,
                ApprovalAuditEventType.STEP_CREATED,
                getUserOrNull(userId),
                null,
                ApprovalSource.SYSTEM,
                "สร้าง approval step ลำดับที่ " + step.getStepNo() + " สำหรับ " + request.getRequestNo(),
                buildAuditDetail(buildMap(
                        "stepNo", step.getStepNo(),
                        "approverRoleCode", step.getApproverRoleCode()
                )),
                userId
        );

        createApprovalTodos(request, step, approvers, userId);
        try {
            sendCurrentStepApprovalCard(request, step, approvers, userId);
        } catch (Exception exception) {
            log.warn("Cannot send approval card for request {}", request.getRequestNo(), exception);
        }

        activityHistoryService.record(
                ActivityEntityType.APPROVAL_REQUEST,
                String.valueOf(request.getId()),
                userId,
                ActivityActorType.USER,
                ActivityAction.REQUEST_APPROVAL,
                ActivitySource.API,
                "สร้างคำขออนุมัติ " + request.getRequestNo(),
                Map.of(
                        "requestType", request.getRequestType(),
                        "entityType", request.getEntityType(),
                        "referenceId", request.getReferenceId()
                )
        );

        return toDto(request);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto createRfqCustomerTransferApprovalRequest(
            RfqHeaderEntity rfqEntity, CustomerEntity targetCustomer, String reason, String userId
    ) throws Exception {
        if (rfqEntity == null || rfqEntity.getCustomer() == null || targetCustomer == null) {
            throw new InvalidRequestException("RFQ current customer and target customer are required.");
        }
        List<UserEntity> approvers = findApproversByRoles(RFQ_CUSTOMER_TRANSFER_APPROVER_ROLES);
        if (approvers.isEmpty()) throw new InvalidRequestException("No SALES_MANAGER or ADMIN approver is available.");
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        String actor = userProfileService.getNameFromId(userId);
        ApprovalRequestEntity request = new ApprovalRequestEntity();
        request.setRequestNo(generateApprovalRequestNo());
        request.setEntityType(ActivityEntityType.RFQ);
        request.setReferenceId(rfqEntity.getId());
        request.setRequestType(ApprovalRequestType.RFQ_CUSTOMER_TRANSFER);
        request.setTemplateCode(RFQ_CUSTOMER_TRANSFER_TEMPLATE_CODE);
        request.setTitle("อนุมัติย้ายลูกค้า RFQ " + rfqEntity.getId());
        request.setStatus(ApprovalRequestStatus.PENDING);
        request.setCurrentStepNo(1);
        request.setRequestedBy(actor);
        request.setRequestedDate(now);
        request.setRequestReason(StringUtils.trimToNull(reason));
        request.setCreatedBy(userId);
        request.setUpdatedBy(userId);
        request.setPayloadJson(objectMapper.writeValueAsString(buildRfqCustomerTransferPayload(rfqEntity, targetCustomer, actor, request.getRequestReason(), now)));
        ApprovalRequestStepEntity step = new ApprovalRequestStepEntity();
        step.setStepNo(1);
        step.setApproverRoleCode(RFQ_CUSTOMER_TRANSFER_APPROVER_ROLES.get(0)); // legacy compatibility
        step.setApproverRoleCodes(RFQ_CUSTOMER_TRANSFER_APPROVER_ROLES);
        step.setStatus(ApprovalStepStatus.PENDING);
        step.setCreatedBy(userId);
        step.setUpdatedBy(userId);
        request.addStep(step);
        request = approvalRequestRepository.save(request);
        recordAudit(request, step, ApprovalAuditEventType.REQUEST_CREATED, getUserOrNull(userId), null, ApprovalSource.SYSTEM,
                "สร้างคำขออนุมัติย้ายลูกค้าของ " + rfqEntity.getId(), buildAuditDetail(Map.of("requestType", request.getRequestType(), "referenceId", request.getReferenceId())), userId);
        recordAudit(request, step, ApprovalAuditEventType.STEP_CREATED, getUserOrNull(userId), null, ApprovalSource.SYSTEM,
                "สร้าง approval step ลำดับที่ 1 สำหรับ " + request.getRequestNo(), buildAuditDetail(buildMap("stepNo", 1, "approverRoleCodes", RFQ_CUSTOMER_TRANSFER_APPROVER_ROLES)), userId);
        createApprovalTodos(request, step, approvers, userId);
        try {
            sendCurrentStepApprovalCard(request, step, approvers, userId);
        } catch (Exception exception) {
            log.warn("Cannot send approval card for request {}", request.getRequestNo(), exception);
        }
        activityHistoryService.record(ActivityEntityType.APPROVAL_REQUEST, String.valueOf(request.getId()), userId, ActivityActorType.USER, ActivityAction.REQUEST_APPROVAL, ActivitySource.API,
                "สร้างคำขออนุมัติ " + request.getRequestNo(), Map.of("requestType", request.getRequestType(), "referenceId", request.getReferenceId()));
        return toDto(request);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto createInvoicePaymentTermApprovalRequest(InvoiceEntity invoiceEntity, String userId) throws Exception {
        if (invoiceEntity == null) {
            throw new InvalidRequestException("Invoice is required.");
        }

        List<UserEntity> approvers = findApproversByRoles(SUPER_ADMIN_APPROVER_ROLES);
        if (approvers.isEmpty()) {
            throw new InvalidRequestException("No SUPER_ADMIN approver is available.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        String actor = userProfileService.getNameFromId(userId);
        ApprovalRequestEntity request = new ApprovalRequestEntity();
        request.setRequestNo(generateApprovalRequestNo());
        request.setEntityType(ActivityEntityType.INVOICE);
        request.setReferenceId(invoiceEntity.getInvoiceNo());
        request.setRequestType(ApprovalRequestType.INVOICE_PAYMENT_TERM);
        request.setTemplateCode(INVOICE_PAYMENT_TERM_TEMPLATE_CODE);
        request.setTitle("อนุมัติใบแจ้งหนี้ " + invoiceEntity.getInvoiceNo());
        request.setStatus(ApprovalRequestStatus.PENDING);
        request.setCurrentStepNo(1);
        request.setRequestedBy(actor);
        request.setRequestedDate(now);
        request.setCreatedBy(userId);
        request.setUpdatedBy(userId);
        request.setPayloadJson(objectMapper.writeValueAsString(buildInvoicePaymentTermPayload(invoiceEntity, actor)));

        ApprovalRequestStepEntity step = new ApprovalRequestStepEntity();
        step.setStepNo(1);
        step.setApproverRoleCode(RoleCode.SUPER_ADMIN.name());
        step.setApproverRoleCodes(SUPER_ADMIN_APPROVER_ROLES);
        step.setStatus(ApprovalStepStatus.PENDING);
        step.setCreatedBy(userId);
        step.setUpdatedBy(userId);
        request.addStep(step);
        request = approvalRequestRepository.save(request);

        recordAudit(request, step, ApprovalAuditEventType.REQUEST_CREATED, getUserOrNull(userId), null,
                ApprovalSource.SYSTEM, "สร้าง approval request สำหรับใบแจ้งหนี้ " + invoiceEntity.getInvoiceNo(),
                buildAuditDetail(Map.of("entityType", request.getEntityType(), "referenceId", request.getReferenceId(),
                        "requestType", request.getRequestType(), "templateCode", request.getTemplateCode())), userId);
        recordAudit(request, step, ApprovalAuditEventType.STEP_CREATED, getUserOrNull(userId), null,
                ApprovalSource.SYSTEM, "สร้าง approval step ลำดับที่ " + step.getStepNo() + " สำหรับ " + request.getRequestNo(),
                buildAuditDetail(buildMap("stepNo", step.getStepNo(), "approverRoleCode", step.getApproverRoleCode())), userId);
        createApprovalTodos(request, step, approvers, userId);
        try {
            sendCurrentStepApprovalCard(request, step, approvers, userId);
        } catch (Exception exception) {
            log.warn("Cannot send approval card for request {}", request.getRequestNo(), exception);
        }
        activityHistoryService.record(ActivityEntityType.APPROVAL_REQUEST, String.valueOf(request.getId()), userId,
                ActivityActorType.USER, ActivityAction.REQUEST_APPROVAL, ActivitySource.API,
                "สร้างคำขออนุมัติ " + request.getRequestNo(), Map.of("requestType", request.getRequestType(),
                        "entityType", request.getEntityType(), "referenceId", request.getReferenceId()));
        return toDto(request);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto createUrgentReadyPoApprovalRequest(
            SalesOrderEntity salesOrderEntity,
            LocalDate paymentScheduleDate,
            String userId
    ) throws Exception {
        if (salesOrderEntity == null) {
            throw new InvalidRequestException("Sales order is required.");
        }

        List<UserEntity> approvers = findApproversByRoles(SUPER_ADMIN_APPROVER_ROLES);
        if (approvers.isEmpty()) {
            throw new InvalidRequestException("No SUPER_ADMIN approver is available.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        String actor = userProfileService.getNameFromId(userId);

        ApprovalRequestEntity request = new ApprovalRequestEntity();
        request.setRequestNo(generateApprovalRequestNo());
        request.setEntityType(ActivityEntityType.SALES_ORDER);
        request.setReferenceId(salesOrderEntity.getSalesOrderNo());
        request.setRequestType(ApprovalRequestType.URGENT_READY_PO);
        request.setTemplateCode(URGENT_READY_PO_TEMPLATE_CODE);
        request.setTitle("อนุมัติคำขอสร้างใบสั่งซื้อ " + salesOrderEntity.getSalesOrderNo());
        request.setStatus(ApprovalRequestStatus.PENDING);
        request.setCurrentStepNo(1);
        request.setRequestedBy(actor);
        request.setRequestedDate(now);
        request.setCreatedBy(userId);
        request.setUpdatedBy(userId);
        request.setPayloadJson(objectMapper.writeValueAsString(
                buildUrgentReadyPoPayload(salesOrderEntity, paymentScheduleDate, actor)
        ));

        ApprovalRequestStepEntity step = new ApprovalRequestStepEntity();
        step.setStepNo(1);
        step.setApproverRoleCode(RoleCode.SUPER_ADMIN.name());
        step.setApproverRoleCodes(SUPER_ADMIN_APPROVER_ROLES);
        step.setStatus(ApprovalStepStatus.PENDING);
        step.setCreatedBy(userId);
        step.setUpdatedBy(userId);
        request.addStep(step);

        request = approvalRequestRepository.save(request);

        recordAudit(
                request,
                step,
                ApprovalAuditEventType.REQUEST_CREATED,
                getUserOrNull(userId),
                null,
                ApprovalSource.SYSTEM,
                "สร้าง approval request สำหรับคำขอสร้างใบสั่งซื้อ " + salesOrderEntity.getSalesOrderNo(),
                buildAuditDetail(Map.of(
                        "entityType", request.getEntityType(),
                        "referenceId", request.getReferenceId(),
                        "requestType", request.getRequestType(),
                        "templateCode", request.getTemplateCode()
                )),
                userId
        );
        recordAudit(
                request,
                step,
                ApprovalAuditEventType.STEP_CREATED,
                getUserOrNull(userId),
                null,
                ApprovalSource.SYSTEM,
                "สร้าง approval step ลำดับที่ " + step.getStepNo() + " สำหรับ " + request.getRequestNo(),
                buildAuditDetail(buildMap(
                        "stepNo", step.getStepNo(),
                        "approverRoleCode", step.getApproverRoleCode()
                )),
                userId
        );

        createApprovalTodos(request, step, approvers, userId);
        try {
            sendCurrentStepApprovalCard(request, step, approvers, userId);
        } catch (Exception exception) {
            log.warn("Cannot send approval card for request {}", request.getRequestNo(), exception);
        }

        activityHistoryService.record(
                ActivityEntityType.APPROVAL_REQUEST,
                String.valueOf(request.getId()),
                userId,
                ActivityActorType.USER,
                ActivityAction.REQUEST_APPROVAL,
                ActivitySource.API,
                "สร้างคำขออนุมัติ " + request.getRequestNo(),
                Map.of(
                        "requestType", request.getRequestType(),
                        "entityType", request.getEntityType(),
                        "referenceId", request.getReferenceId()
                )
        );

        return toDto(request);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto createPurchaseOrderProofApprovalRequest(
            PurchaseOrderProofEntity proof,
            PurchaseOrderProofRevisionEntity revision,
            String userId
    ) throws Exception {
        if (proof == null || proof.getId() == null || revision == null || revision.getId() == null
                || proof.getAssignedSalesUser() == null) {
            throw new InvalidRequestException("Purchase order proof, revision and assigned sales user are required.");
        }

        UserEntity approver = proof.getAssignedSalesUser();
        if (!Status.ACTIVE.equals(approver.getStatus())) {
            throw new InvalidRequestException("Assigned sales user is not active.");
        }

        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        String actor = userProfileService.getNameFromId(userId);
        PurchaseOrderEntity purchaseOrder = proof.getPurchaseOrder();
        SalesOrderEntity salesOrder = purchaseOrder.getSalesOrder();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("proofId", proof.getId());
        payload.put("purchaseOrderNo", purchaseOrder.getPurchaseOrderNo());
        payload.put("salesOrderNo", salesOrder != null ? salesOrder.getSalesOrderNo() : null);
        payload.put("customerName", salesOrder != null
                ? StringUtils.defaultIfBlank(salesOrder.getCustomerNameSnapshot(),
                salesOrder.getCustomer() != null ? salesOrder.getCustomer().getCustomerName() : "-") : "-");
        payload.put("proofType", proof.getProofType().getId().getCode());
        payload.put("proofTypeName", StringUtils.defaultIfBlank(
                proof.getProofType().getNameTh(),
                StringUtils.defaultIfBlank(proof.getProofType().getNameEn(), proof.getProofType().getId().getCode())
        ));
        payload.put("revisionNo", revision.getRevisionNo());
        payload.put("attachmentCount", revision.getAttachments().size());
        payload.put("requesterName", actor);
        payload.put("note", revision.getProcurementNote());
        payload.put("dueDate", revision.getDueDate() != null ? revision.getDueDate().toString() : null);

        ApprovalRequestEntity request = new ApprovalRequestEntity();
        request.setRequestNo(generateApprovalRequestNo());
        request.setEntityType(ActivityEntityType.PURCHASE_ORDER_PROOF);
        request.setReferenceId(String.valueOf(proof.getId()));
        request.setRequestType(ApprovalRequestType.PURCHASE_ORDER_PROOF);
        request.setTemplateCode(PURCHASE_ORDER_PROOF_TEMPLATE_CODE);
        request.setTitle("พรูฟงาน " + purchaseOrder.getPurchaseOrderNo() + " Revision " + revision.getRevisionNo());
        request.setStatus(ApprovalRequestStatus.PENDING);
        request.setCurrentStepNo(1);
        request.setRequestedBy(actor);
        request.setRequestedDate(now);
        request.setRequestReason(StringUtils.trimToNull(revision.getProcurementNote()));
        request.setPayloadJson(objectMapper.writeValueAsString(payload));
        request.setCreatedBy(userId);
        request.setUpdatedBy(userId);

        ApprovalRequestStepEntity step = new ApprovalRequestStepEntity();
        step.setStepNo(1);
        step.setApproverUser(approver);
        step.setApproverRoleCodes(PURCHASE_ORDER_PROOF_OVERRIDE_ROLES);
        step.setStatus(ApprovalStepStatus.PENDING);
        step.setCreatedBy(userId);
        step.setUpdatedBy(userId);
        request.addStep(step);

        request = approvalRequestRepository.save(request);
        recordAudit(request, step, ApprovalAuditEventType.REQUEST_CREATED, getUserOrNull(userId), null,
                ApprovalSource.SYSTEM, "สร้างคำขอพรูฟงาน " + purchaseOrder.getPurchaseOrderNo(),
                buildAuditDetail(payload), userId);
        recordAudit(request, step, ApprovalAuditEventType.STEP_CREATED, getUserOrNull(userId), null,
                ApprovalSource.SYSTEM, "ส่งให้ " + approver.getDisplayName() + " ตรวจพรูฟ",
                buildAuditDetail(buildMap("approverUserId", approver.getId(), "revisionNo", revision.getRevisionNo())), userId);

        createApprovalTodos(request, step, List.of(approver), userId);
        // Persist the action keys with the approval before publishing links to LINE.
        step.setApproveActionKey(generateActionKey());
        step.setRejectActionKey(generateActionKey());
        approvalRequestStepRepository.save(step);
        sendProofApprovalCardAfterCommit(request.getId(), step.getId(), approver.getId(), userId);

        activityHistoryService.record(ActivityEntityType.APPROVAL_REQUEST, String.valueOf(request.getId()), userId,
                ActivityActorType.USER, ActivityAction.REQUEST_APPROVAL, ActivitySource.API,
                "สร้างคำขออนุมัติงานพรูฟ " + request.getRequestNo(),
                buildMap("proofId", proof.getId(), "purchaseOrderNo", purchaseOrder.getPurchaseOrderNo(),
                        "revisionNo", revision.getRevisionNo()));
        return toDto(request);
    }

    @Transactional(rollbackFor = Exception.class)
    public void resendPurchaseOrderProofApprovalCard(ApprovalRequestEntity request, String actorUserId)
            throws Exception {
        if (request == null || request.getRequestType() != ApprovalRequestType.PURCHASE_ORDER_PROOF
                || request.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new InvalidRequestException("Proof approval request is not pending.");
        }
        ApprovalRequestStepEntity step = request.getSteps().stream()
                .filter(candidate -> candidate.getStepNo().equals(request.getCurrentStepNo()))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("Current proof approval step not found."));
        if (step.getStatus() != ApprovalStepStatus.PENDING || step.getApproverUser() == null) {
            throw new InvalidRequestException("Current proof approval step is not pending.");
        }
        if (StringUtils.isBlank(step.getApproveActionKey())) {
            step.setApproveActionKey(generateActionKey());
        }
        if (StringUtils.isBlank(step.getRejectActionKey())) {
            step.setRejectActionKey(generateActionKey());
        }
        sendCurrentStepApprovalCard(request, step, List.of(step.getApproverUser()), actorUserId);
    }

    private void sendProofApprovalCardAfterCommit(Long requestId, Long stepId, String approverId, String userId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Proof approval notification requires an active transaction.");
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    // Notification timestamps and audit rows must commit in their own transaction.
                    TransactionTemplate notificationTransaction = new TransactionTemplate(transactionManager);
                    notificationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                    notificationTransaction.executeWithoutResult(status -> {
                        ApprovalRequestEntity request = approvalRequestRepository.findById(requestId).orElseThrow();
                        ApprovalRequestStepEntity step = approvalRequestStepRepository.findById(stepId).orElseThrow();
                        UserEntity approver = userRepository.findById(approverId).orElseThrow();
                        try {
                            sendCurrentStepApprovalCard(request, step, List.of(approver), userId);
                        } catch (Exception exception) {
                            status.setRollbackOnly();
                            log.warn("Cannot send proof approval notification for request {}", requestId, exception);
                        }
                    });
                } catch (Exception exception) {
                    log.warn("Cannot complete proof approval notification for request {}", requestId, exception);
                }
            }
        });
    }

    @Transactional(readOnly = true)
    public ApprovalRequestDto getLatestApprovalByEntity(ActivityEntityType entityType, String referenceId)
            throws DataNotFoundException {
        ApprovalRequestEntity entity = approvalRequestRepository
                .findFirstByEntityTypeAndReferenceIdAndStatusInOrderByCreatedDateDesc(
                        entityType,
                        referenceId,
                        List.of(
                                ApprovalRequestStatus.PENDING,
                                ApprovalRequestStatus.APPROVED,
                                ApprovalRequestStatus.REJECTED,
                                ApprovalRequestStatus.CANCELLED
                        )
                )
                .orElseThrow(() -> new DataNotFoundException("Approval request for " + entityType + " " + referenceId + " not found."));
        return toDto(entity);
    }

    @Transactional(readOnly = true)
    public Optional<ApprovalRequestDto> findUrgentRfqApproval(String rfqId) {
        return approvalRequestRepository
                .findFirstByEntityTypeAndReferenceIdAndRequestTypeOrderByCreatedDateDesc(
                        ActivityEntityType.RFQ, rfqId, ApprovalRequestType.URGENT_RFQ
                )
                .map(this::toSummaryDto);
    }

    @Transactional(readOnly = true)
    public boolean hasUrgentRfqApproval(String rfqId) {
        return approvalRequestRepository
                .findFirstByEntityTypeAndReferenceIdAndRequestTypeOrderByCreatedDateDesc(
                        ActivityEntityType.RFQ, rfqId, ApprovalRequestType.URGENT_RFQ
                )
                .isPresent();
    }

    @Transactional(readOnly = true)
    public List<ApprovalRequestDto> getPendingUrgentRfqApprovals() {
        return approvalRequestRepository.findAllByEntityTypeAndRequestTypeAndStatusOrderByRequestedDateDesc(
                ActivityEntityType.RFQ,
                ApprovalRequestType.URGENT_RFQ,
                ApprovalRequestStatus.PENDING
        ).stream().map(this::toSummaryDto).toList();
    }

    @Transactional(readOnly = true)
    public Optional<ApprovalRequestDto> findRfqCustomerTransferApproval(String rfqId) {
        return approvalRequestRepository.findFirstByEntityTypeAndReferenceIdAndRequestTypeOrderByCreatedDateDesc(ActivityEntityType.RFQ, rfqId, ApprovalRequestType.RFQ_CUSTOMER_TRANSFER).map(this::toSummaryDto);
    }

    @Transactional(readOnly = true)
    public Map<String, ApprovalRequestDto> findLatestRfqApprovalSummaries(
            List<String> rfqIds, ApprovalRequestType requestType
    ) {
        if (rfqIds == null || rfqIds.isEmpty()) return Map.of();
        Map<String, ApprovalRequestDto> approvals = new HashMap<>();
        approvalRequestRepository.findAllByEntityTypeAndReferenceIdInAndRequestTypeOrderByCreatedDateDesc(
                        ActivityEntityType.RFQ, rfqIds, requestType
                ).forEach(request -> approvals.putIfAbsent(request.getReferenceId(), toSummaryDto(request)));
        return approvals;
    }

    @Transactional(readOnly = true)
    public boolean hasPendingRfqCustomerTransferApproval(String rfqId) {
        return approvalRequestRepository.existsByEntityTypeAndReferenceIdAndRequestTypeAndStatus(ActivityEntityType.RFQ, rfqId, ApprovalRequestType.RFQ_CUSTOMER_TRANSFER, ApprovalRequestStatus.PENDING);
    }

    @Transactional(readOnly = true)
    public List<ApprovalRequestDto> getPendingRfqCustomerTransferApprovals() {
        return approvalRequestRepository.findAllByEntityTypeAndRequestTypeAndStatusOrderByRequestedDateDesc(ActivityEntityType.RFQ, ApprovalRequestType.RFQ_CUSTOMER_TRANSFER, ApprovalRequestStatus.PENDING).stream().map(this::toSummaryDto).toList();
    }

    @Transactional(readOnly = true)
    public List<ApprovalRequestDto> getPendingUrgentReadyPoApprovals() {
        return approvalRequestRepository.findAllByEntityTypeAndRequestTypeAndStatusOrderByRequestedDateDesc(
                ActivityEntityType.SALES_ORDER,
                ApprovalRequestType.URGENT_READY_PO,
                ApprovalRequestStatus.PENDING
        ).stream().map(this::toSummaryDto).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto approveLatestApprovalByEntity(ActivityEntityType entityType, String referenceId, String userId)
            throws DataNotFoundException, InvalidRequestException {
        ApprovalRequestEntity request = getPendingRequestForEntity(entityType, referenceId);
        ApprovalRequestStepEntity step = getCurrentPendingStep(request);
        validateUserCanAct(step, userId);
        return approveStep(request, step, getUserOrThrow(userId), null, ApprovalSource.WEB);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto approveLatestApprovalByEntityAndType(ActivityEntityType entityType, String referenceId, ApprovalRequestType requestType, String userId) throws DataNotFoundException, InvalidRequestException {
        ApprovalRequestEntity request = getPendingRequestForEntityAndType(entityType, referenceId, requestType);
        ApprovalRequestStepEntity step = getCurrentPendingStep(request);
        validateUserCanAct(step, userId);
        return approveStep(request, step, getUserOrThrow(userId), null, ApprovalSource.WEB);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto rejectLatestApprovalByEntityAndType(ActivityEntityType entityType, String referenceId, ApprovalRequestType requestType, String reason, String userId) throws DataNotFoundException, InvalidRequestException {
        if (StringUtils.isBlank(reason)) throw new InvalidRequestException("reason is required.");
        ApprovalRequestEntity request = getPendingRequestForEntityAndType(entityType, referenceId, requestType);
        ApprovalRequestStepEntity step = getCurrentPendingStep(request);
        validateUserCanAct(step, userId);
        return rejectStep(request, step, getUserOrThrow(userId), null, reason.trim(), ApprovalSource.WEB);
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancelLatestApprovalByEntityAndType(
            ActivityEntityType entityType,
            String referenceId,
            ApprovalRequestType requestType,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        ApprovalRequestEntity request = getPendingRequestForEntityAndType(entityType, referenceId, requestType);
        ApprovalRequestStepEntity step = getCurrentPendingStep(request);
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());
        step.setStatus(ApprovalStepStatus.SKIPPED);
        step.setActedAt(now);
        step.setUpdatedBy(userId);
        approvalRequestStepRepository.save(step);
        request.setStatus(ApprovalRequestStatus.CANCELLED);
        request.setUpdatedBy(userId);
        request.setUpdatedDate(now);
        approvalRequestRepository.save(request);
        recordAudit(request, step, ApprovalAuditEventType.CANCELLED, getUserOrNull(userId), null,
                ApprovalSource.WEB, "ยกเลิก approval request " + request.getRequestNo(),
                buildAuditDetail(Map.of("status", request.getStatus())), userId);
        userTodoService.markTodosAsDone(userTodoService.findActiveTodosByTarget(
                ActivityEntityType.APPROVAL_REQUEST.name(), String.valueOf(request.getId()),
                List.of(UserTodoStatus.TODO, UserTodoStatus.IN_PROGRESS)), userId);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto rejectLatestApprovalByEntity(
            ActivityEntityType entityType,
            String referenceId,
            String reason,
            String userId
    ) throws DataNotFoundException, InvalidRequestException {
        if (StringUtils.isBlank(reason)) {
            throw new InvalidRequestException("reason is required.");
        }
        ApprovalRequestEntity request = getPendingRequestForEntity(entityType, referenceId);
        ApprovalRequestStepEntity step = getCurrentPendingStep(request);
        validateUserCanAct(step, userId);
        return rejectStep(request, step, getUserOrThrow(userId), null, reason.trim(), ApprovalSource.WEB);
    }

    @Transactional(readOnly = true)
    public ApprovalRejectTokenResolveResponse resolveRejectToken(String token) throws DataNotFoundException, InvalidRequestException {
        ApprovalTokenClaims claims = parseApprovalToken(token, ACTION_REJECT_FORM);
        ApprovalRequestEntity request = getApprovalRequestById(claims.requestId());
        ApprovalRequestStepEntity step = getStepById(request, claims.stepId());

        return ApprovalRejectTokenResolveResponse.builder()
                .requestId(request.getId())
                .stepId(step.getId())
                .requestNo(request.getRequestNo())
                .title(request.getTitle())
                .entityType(request.getEntityType())
                .referenceId(request.getReferenceId())
                .requestType(request.getRequestType())
                .status(request.getStatus())
                .currentStepNo(request.getCurrentStepNo())
                .approverRoleCode(step.getApproverRoleCode())
                .approverRoleCodes(step.getApproverRoles().stream().map(ApprovalRequestStepRoleEntity::getRoleCode).toList())
                .approverDisplayName(step.getApproverUser() != null ? step.getApproverUser().getDisplayName() : step.getApproverRoleCode())
                .rejectReason(step.getRejectReason())
                .payload(parsePayload(request.getPayloadJson()))
                .requestedDate(request.getRequestedDate())
                .actedAt(step.getActedAt())
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalRequestDto rejectByToken(String token, String reason) throws DataNotFoundException, InvalidRequestException {
        if (StringUtils.isBlank(reason)) {
            throw new InvalidRequestException("reason is required.");
        }

        ApprovalTokenClaims claims = parseApprovalToken(token, ACTION_REJECT_FORM);
        ApprovalRequestEntity request = getApprovalRequestById(claims.requestId());
        ApprovalRequestStepEntity step = getStepById(request, claims.stepId());

        if (request.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new InvalidRequestException("Approval request is not pending.");
        }
        if (step.getStatus() != ApprovalStepStatus.PENDING) {
            throw new InvalidRequestException("Approval step is not pending.");
        }

        UserEntity actorUser = resolveLineActorOrRoleActor(step, claims.actorLineUserId());
        ApprovalRequestDto response = rejectStep(request, step, actorUser, claims.actorLineUserId(), reason.trim(), ApprovalSource.WEB);
        if (StringUtils.isNotBlank(claims.actorLineUserId())) {
            try {
                lineMessageService.sendTextMessageToLineUser(
                        claims.actorLineUserId(),
                        "คำขออนุมัติ " + request.getRequestNo() + " นี้ถูกปฏิเสธแล้ว"
                );
            } catch (Exception exception) {
                log.warn("Cannot send reject confirmation to line user {}", claims.actorLineUserId(), exception);
            }
        }
        return response;
    }

    @Transactional(rollbackFor = Exception.class)
    public void handleLinePostback(String lineUserId, String webhookEventId, String postbackData)
            throws Exception {
        Map<String, String> data = parsePostbackData(postbackData);
        if (!"approval".equalsIgnoreCase(data.get("type"))) {
            return;
        }

        String action = data.get("action");
        String actionKey = data.get("key");
        if (StringUtils.isBlank(action) || StringUtils.isBlank(actionKey)) {
            throw new InvalidRequestException("Approval postback payload is invalid.");
        }

        ApprovalRequestStepEntity step = resolveStepByActionKey(action, actionKey);
        ApprovalRequestEntity request = step.getApprovalRequest();

        recordAudit(
                request,
                step,
                ApprovalAuditEventType.POSTBACK_RECEIVED,
                resolveOptionalUserByLineUserId(lineUserId),
                lineUserId,
                ApprovalSource.LINE_POSTBACK,
                "รับ LINE postback สำหรับ approval request " + request.getRequestNo(),
                buildAuditDetail(Map.of(
                        "webhookEventId", webhookEventId,
                        "action", action,
                        "postbackData", postbackData
                )),
                "LINE_POSTBACK"
        );

        if (ACTION_APPROVE.equalsIgnoreCase(action)) {
            approveStep(request, step, resolveLineActorOrRoleActor(step, lineUserId), lineUserId, ApprovalSource.LINE_POSTBACK);
            lineMessageService.sendTextMessageToLineUser(
                    lineUserId,
                    "คำขออนุมัติ " + request.getRequestNo() + " นี้ได้รับการอนุมัติแล้ว"
            );
            return;
        }

        if (ACTION_REJECT.equalsIgnoreCase(action)) {
            String rejectToken = buildApprovalToken(request.getId(), step.getId(), ACTION_REJECT_FORM, lineUserId, SOURCE_WEB, 24 * 60 * 60);
            String rejectUrl = buildRejectFormUrl(rejectToken);

            recordAudit(
                    request,
                    step,
                    ApprovalAuditEventType.REJECT_LINK_OPENED,
                    resolveOptionalUserByLineUserId(lineUserId),
                    lineUserId,
                    ApprovalSource.LINE_POSTBACK,
                    "ส่งลิงก์กรอกเหตุผลปฏิเสธสำหรับ approval request " + request.getRequestNo(),
                    buildAuditDetail(Map.of("rejectUrl", rejectUrl)),
                    "LINE_POSTBACK"
            );

            lineMessageService.sendTextMessageToLineUser(
                    lineUserId,
                    "กรุณาระบุเหตุผลในการไม่อนุมัติผ่านลิงก์นี้\n" + rejectUrl
            );
            return;
        }

        throw new InvalidRequestException("Unsupported approval action.");
    }

    private ApprovalRequestDto approveStep(
            ApprovalRequestEntity request,
            ApprovalRequestStepEntity step,
            UserEntity actorUser,
            String actorLineUserId,
            ApprovalSource source
    ) throws DataNotFoundException, InvalidRequestException {
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        if (request.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new InvalidRequestException("Approval request is not pending.");
        }
        if (step.getStatus() != ApprovalStepStatus.PENDING) {
            throw new InvalidRequestException("Approval step is not pending.");
        }

        step.setStatus(ApprovalStepStatus.APPROVED);
        step.setActedAt(now);
        step.setActedByUser(actorUser);
        step.setActedByLineUserId(StringUtils.defaultIfBlank(actorLineUserId, actorUser.getLineUserId()));
        step.setActionChannel(source);
        step.setUpdatedBy(actorUser.getId());
        approvalRequestStepRepository.save(step);

        request.setStatus(ApprovalRequestStatus.APPROVED);
        request.setApprovedDate(now);
        request.setUpdatedBy(actorUser.getId());
        request.setUpdatedDate(now);
        approvalRequestRepository.save(request);

        recordAudit(
                request,
                step,
                ApprovalAuditEventType.APPROVED,
                actorUser,
                step.getActedByLineUserId(),
                source,
                "อนุมัติ approval request " + request.getRequestNo(),
                buildAuditDetail(Map.of("status", request.getStatus(), "stepStatus", step.getStatus())),
                actorUser.getId()
        );
        recordAudit(
                request,
                step,
                ApprovalAuditEventType.COMPLETED,
                actorUser,
                step.getActedByLineUserId(),
                source,
                "approval request " + request.getRequestNo() + " เสร็จสิ้น",
                buildAuditDetail(Map.of("status", request.getStatus())),
                actorUser.getId()
        );

        approvalBusinessService.handleApproved(request, actorUser.getId(), source);

        activityHistoryService.record(
                ActivityEntityType.APPROVAL_REQUEST,
                String.valueOf(request.getId()),
                actorUser.getId(),
                ActivityActorType.USER,
                ActivityAction.APPROVE,
                source == ApprovalSource.LINE_POSTBACK ? ActivitySource.LINE : ActivitySource.API,
                "อนุมัติคำขอ " + request.getRequestNo(),
                buildMap("entityType", request.getEntityType(), "referenceId", request.getReferenceId())
        );

        return toDto(request);
    }

    private ApprovalRequestDto rejectStep(
            ApprovalRequestEntity request,
            ApprovalRequestStepEntity step,
            UserEntity actorUser,
            String actorLineUserId,
            String reason,
            ApprovalSource source
    ) throws DataNotFoundException, InvalidRequestException {
        ZonedDateTime now = ZonedDateTime.now(DateUtil.getTimeZone());

        if (request.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new InvalidRequestException("Approval request is not pending.");
        }
        if (step.getStatus() != ApprovalStepStatus.PENDING) {
            throw new InvalidRequestException("Approval step is not pending.");
        }

        step.setStatus(ApprovalStepStatus.REJECTED);
        step.setActedAt(now);
        step.setActedByUser(actorUser);
        step.setActedByLineUserId(StringUtils.defaultIfBlank(actorLineUserId, actorUser.getLineUserId()));
        step.setActionChannel(source);
        step.setRejectReason(reason);
        step.setUpdatedBy(actorUser.getId());
        approvalRequestStepRepository.save(step);

        request.setStatus(ApprovalRequestStatus.REJECTED);
        request.setRejectedDate(now);
        request.setRejectReason(reason);
        request.setUpdatedBy(actorUser.getId());
        request.setUpdatedDate(now);
        approvalRequestRepository.save(request);

        recordAudit(
                request,
                step,
                ApprovalAuditEventType.REJECTED,
                actorUser,
                step.getActedByLineUserId(),
                source,
                "ปฏิเสธ approval request " + request.getRequestNo(),
                buildAuditDetail(Map.of("status", request.getStatus(), "stepStatus", step.getStatus(), "reason", reason)),
                actorUser.getId()
        );

        approvalBusinessService.handleRejected(request, actorUser.getId(), source, reason);

        activityHistoryService.record(
                ActivityEntityType.APPROVAL_REQUEST,
                String.valueOf(request.getId()),
                actorUser.getId(),
                ActivityActorType.USER,
                ActivityAction.REJECT,
                source == ApprovalSource.LINE_POSTBACK ? ActivitySource.LINE : ActivitySource.API,
                "ปฏิเสธคำขอ " + request.getRequestNo(),
                buildMap("entityType", request.getEntityType(), "referenceId", request.getReferenceId(), "reason", reason)
        );

        return toDto(request);
    }

    private void sendCurrentStepApprovalCard(
            ApprovalRequestEntity request,
            ApprovalRequestStepEntity step,
            List<UserEntity> approvers,
            String userId
    ) throws Exception {
        Map<String, Object> payload = parsePayload(request.getPayloadJson());

        for (UserEntity approver : approvers) {
            if (StringUtils.isBlank(approver.getLineUserId())) {
                continue;
            }

            if (StringUtils.isBlank(step.getApproveActionKey())) {
                step.setApproveActionKey(generateActionKey());
            }
            if (StringUtils.isBlank(step.getRejectActionKey())) {
                step.setRejectActionKey(generateActionKey());
            }

            Map<String, String> placeholders = buildApprovalPlaceholders(
                    request,
                    payload,
                    approver,
                    "type=approval&action=" + ACTION_APPROVE + "&key=" + step.getApproveActionKey(),
                    "type=approval&action=" + ACTION_REJECT + "&key=" + step.getRejectActionKey()
            );

            JsonNode message = approvalTemplateService.renderTemplate(request.getTemplateCode(), placeholders);
            lineMessageService.sendFlexMessage(approver.getLineUserId(), message);
        }

        step.setSentAt(ZonedDateTime.now(DateUtil.getTimeZone()));
        step.setUpdatedBy(userId);
        approvalRequestStepRepository.save(step);

        recordAudit(
                request,
                step,
                ApprovalAuditEventType.STEP_SENT,
                getUserOrNull(userId),
                null,
                ApprovalSource.SYSTEM,
                "ส่ง LINE approval card สำหรับ " + request.getRequestNo(),
                buildAuditDetail(Map.of(
                        "recipientCount", approvers.size(),
                        "lineRecipientCount", approvers.stream().filter(user -> StringUtils.isNotBlank(user.getLineUserId())).count()
                )),
                userId
        );
    }

    private void createApprovalTodos(
            ApprovalRequestEntity request,
            ApprovalRequestStepEntity step,
            List<UserEntity> approvers,
            String userId
    ) {
        String targetPath = approvalBusinessService.buildTargetPath(request);
        Map<String, Object> payload = parsePayload(request.getPayloadJson());
        ZonedDateTime dueDate = parseDueDate(payload.get("dueDate"));
        if (dueDate == null) {
            dueDate = ZonedDateTime.now(DateUtil.getTimeZone()).plusDays(1);
        }
        UserTodoType todoType = request.getRequestType() == ApprovalRequestType.PURCHASE_ORDER_PROOF
                ? UserTodoType.PURCHASE_ORDER
                : UserTodoType.PRICE_INQUIRY;

        for (UserEntity approver : approvers) {
            userTodoService.buildUserTodoEntity(
                    approver,
                    todoType,
                    request.getTitle(),
                    "มีรายการรออนุมัติ " + request.getRequestNo(),
                    UserTodoStatus.TODO,
                    UserTodoPriority.URGENT,
                    ActivityEntityType.APPROVAL_REQUEST.name(),
                    String.valueOf(request.getId()),
                    targetPath,
                    dueDate,
                    step.getStepNo(),
                    userId
            );
        }
    }

    private String generateApprovalRequestNo() {
        return generatedIdSequenceService.getNextIdWithMonth(BusinessConstant.DocumentPrefix.APPROVAL_REQUEST_PREFIX, 4);
    }

    private Map<String, Object> buildUrgentRfqPayload(
            RfqHeaderEntity rfqEntity,
            String actorName,
            String requestReason,
            ZonedDateTime requestedDate
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        String productFamilyName = rfqEntity.getProductFamilyEntity() != null
                ? rfqEntity.getProductFamilyEntity().getNameTh()
                : rfqEntity.getProductFamily();
        String productMaterialName = rfqEntity.getMaterial() != null
                ? StringUtils.defaultIfBlank(rfqEntity.getMaterial().getNameTh(), rfqEntity.getMaterialCode())
                : rfqEntity.getMaterialCode();
        String productType = StringUtils.join(
                List.of(
                        StringUtils.trimToNull(productFamilyName),
                        StringUtils.trimToNull(productMaterialName)
                ).stream().filter(Objects::nonNull).toList(),
                " / "
        );

        payload.put("rfqId", rfqEntity.getId());
        payload.put("customerName", rfqEntity.getCustomer() != null ? rfqEntity.getCustomer().getCustomerName() : "-");
        payload.put("contactName", rfqEntity.getContactName());
        payload.put("productFamily", productFamilyName);
        payload.put("productMaterial", productMaterialName);
        payload.put("productType", StringUtils.defaultIfBlank(productType, "-"));
        payload.put("capacity", rfqEntity.getCapacity());
        payload.put("salesName", actorName);
        payload.put("urgentReason", requestReason);
        payload.put("requestedDate", requestedDate != null ? requestedDate.toString() : null);
        payload.put("orderTypeName", rfqEntity.getOrderType() != null ? rfqEntity.getOrderType().getNameTh() : null);
        payload.put("rfqTypeName", rfqEntity.getRfqType() != null ? rfqEntity.getRfqType().getNameTh() : null);
        payload.put("statusText", "รออนุมัติ");
        return payload;
    }

    private Map<String, Object> buildRfqCustomerTransferPayload(RfqHeaderEntity rfq, CustomerEntity target, String actor, String reason, ZonedDateTime requestedDate) {
        CustomerEntity current = rfq.getCustomer();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rfqId", rfq.getId());
        payload.put("currentCustomerId", current.getId());
        payload.put("currentCustomerName", StringUtils.defaultIfBlank(current.getCustomerName(), current.getCompanyName()));
        payload.put("targetCustomerId", target.getId());
        payload.put("targetCustomerName", StringUtils.defaultIfBlank(target.getCustomerName(), target.getCompanyName()));
        payload.put("requesterName", actor);
        payload.put("reason", reason);
        payload.put("requestedDate", requestedDate.toString());
        payload.put("statusText", "รออนุมัติ");
        return payload;
    }

    private Map<String, Object> buildUrgentReadyPoPayload(
            SalesOrderEntity salesOrderEntity,
            LocalDate paymentScheduleDate,
            String actorName
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("salesOrderNo", salesOrderEntity.getSalesOrderNo());
        payload.put("customerName", salesOrderEntity.getCustomer() != null ? salesOrderEntity.getCustomer().getCustomerName() : "-");
        payload.put("requesterName", actorName);
        payload.put("urgentReason", salesOrderEntity.getUrgentRequestReason());
        payload.put("requestedDate", salesOrderEntity.getUrgentRequestedDate() != null ? salesOrderEntity.getUrgentRequestedDate().toString() : null);
        payload.put(
                "paymentScheduleDate",
                paymentScheduleDate == null ? null : paymentScheduleDate.toString()
        );
        payload.put("requestPo", salesOrderEntity.getRequestPo());
        payload.put("procurementStatus", salesOrderEntity.getProcurementStatus() != null ? salesOrderEntity.getProcurementStatus().name() : null);
        payload.put("statusText", "รออนุมัติ");
        return payload;
    }

    private Map<String, Object> buildInvoicePaymentTermPayload(InvoiceEntity invoiceEntity, String actorName) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("invoiceNo", invoiceEntity.getInvoiceNo());
        payload.put("salesOrderId", invoiceEntity.getSalesOrder().getSalesOrderNo());
        payload.put("customerName", StringUtils.defaultIfBlank(invoiceEntity.getCustomer().getCustomerName(), "-"));
        payload.put("requesterName", actorName);
        String customerPaymentTerm = invoiceEntity.getCustomer().getCustomerPaymentTerm().getNameTh();
        String newPaymentTerm = invoiceEntity.getCustomerPaymentTerm().getNameTh();
        payload.put("paymentTerm", customerPaymentTerm);
        payload.put("newPaymentTerm", newPaymentTerm);
        payload.put("urgentReason", "ลูกค้าขอเปลี่ยนเงื่อนไขการชำระเงินจาก " + customerPaymentTerm + " เป็น " + newPaymentTerm + " สำหรับใบแจ้งหนี้่ใบนี้");
        payload.put("statusText", "รออนุมัติ");
        return payload;
    }

    private Map<String, String> buildApprovalPlaceholders(
            ApprovalRequestEntity request,
            Map<String, Object> payload,
            UserEntity approver,
            String approvePostbackData,
            String rejectPostbackData
    ) throws InvalidRequestException {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("altText", "มีรายการรอการอนุมัติ " + StringUtils.defaultString(request.getReferenceId()));
        placeholders.put("requestTitle", "คำขออนุมัติ");
        if (request.getRequestType() == ApprovalRequestType.PURCHASE_ORDER_PROOF) {
            placeholders.put("entityLabel", "งานตัวอย่างรอพรูฟ");
            placeholders.put("requestNo", String.valueOf(payload.getOrDefault("purchaseOrderNo", "-")));
            placeholders.put("salesOrderId", String.valueOf(payload.getOrDefault("salesOrderNo", "-")));
            placeholders.put("customerName", String.valueOf(payload.getOrDefault("customerName", "-")));
            placeholders.put("proofType", String.valueOf(
                    payload.getOrDefault("proofTypeName", payload.getOrDefault("proofType", "-"))));
            placeholders.put("revisionNo", String.valueOf(payload.getOrDefault("revisionNo", "-")));
            placeholders.put("attachmentCount", String.valueOf(payload.getOrDefault("attachmentCount", "0")));
            placeholders.put("requesterName", String.valueOf(payload.getOrDefault("requesterName", request.getRequestedBy())));
            placeholders.put("urgentReason", String.valueOf(payload.getOrDefault("note", "-")));
        } else if (request.getRequestType() == ApprovalRequestType.URGENT_READY_PO) {
            placeholders.put("entityLabel", "คำขอสร้างใบสั่งซื้อ");
            placeholders.put("requestNo", String.valueOf(payload.getOrDefault("salesOrderNo", request.getReferenceId())));
            placeholders.put("customerName", String.valueOf(payload.getOrDefault("customerName", "-")));
            placeholders.put("requesterName", String.valueOf(payload.getOrDefault("requesterName", request.getRequestedBy())));
            placeholders.put(
                    "paymentScheduleDate",
                    String.valueOf(payload.getOrDefault("paymentScheduleDate", "-"))
            );
            placeholders.put("urgentReason", String.valueOf(payload.getOrDefault("urgentReason", "-")));
        } else if (request.getRequestType() == ApprovalRequestType.INVOICE_PAYMENT_TERM) {
            placeholders.put("entityLabel", "ใบแจ้งหนี้รออนุมัติ");
            placeholders.put("requestNo", String.valueOf(payload.getOrDefault("invoiceNo", request.getReferenceId())));
            placeholders.put("salesOrderId", String.valueOf(payload.getOrDefault("salesOrderId", "-")));
            placeholders.put("customerName", String.valueOf(payload.getOrDefault("customerName", "-")));
            placeholders.put("requesterName", String.valueOf(payload.getOrDefault("requesterName", request.getRequestedBy())));
            placeholders.put("urgentReason", String.valueOf(payload.getOrDefault("urgentReason", "-")));
        } else if (request.getRequestType() == ApprovalRequestType.RFQ_CUSTOMER_TRANSFER) {
            placeholders.put("entityLabel", "คำขอย้ายลูกค้า RFQ");
            placeholders.put("requestNo", String.valueOf(payload.getOrDefault("rfqId", request.getReferenceId())));
            placeholders.put("customerName", String.valueOf(payload.getOrDefault("currentCustomerName", "-")) + " → " + String.valueOf(payload.getOrDefault("targetCustomerName", "-")));
            placeholders.put("currentCustomerName", String.valueOf(payload.getOrDefault("currentCustomerName", "-")));
            placeholders.put("targetCustomerName", String.valueOf(payload.getOrDefault("targetCustomerName", "-")));
            placeholders.put("requesterName", String.valueOf(payload.getOrDefault("requesterName", request.getRequestedBy())));
            placeholders.put("urgentReason", String.valueOf(payload.getOrDefault("reason", "-")));
        } else {
            placeholders.put("entityLabel", "คำขอราคาเร่งด่วน");
            placeholders.put("requestNo", String.valueOf(payload.getOrDefault("rfqId", request.getReferenceId())));
            placeholders.put("customerName", String.valueOf(payload.getOrDefault("customerName", "-")));
            placeholders.put("orderTypeName", String.valueOf(payload.getOrDefault("orderTypeName", "-")));
            placeholders.put("rfqTypeName", String.valueOf(payload.getOrDefault("rfqTypeName", "-")));
            placeholders.put("productType", String.valueOf(payload.getOrDefault("productType", "-")));
            placeholders.put("capacity", String.valueOf(payload.getOrDefault("capacity", "-")));
            placeholders.put("requesterName", String.valueOf(payload.getOrDefault("salesName", request.getRequestedBy())));
            placeholders.put("urgentReason", String.valueOf(payload.getOrDefault("urgentReason", "-")));
        }
        placeholders.put("statusText", "รออนุมัติ");
        placeholders.put("approverName", approver.getDisplayName());
        placeholders.put("detailUrl", buildDetailUrl(request));
        placeholders.put("approvePostbackData", approvePostbackData);
        placeholders.put("rejectPostbackData", rejectPostbackData);
        return placeholders;
    }

    private String buildDetailUrl(ApprovalRequestEntity request) throws InvalidRequestException {
        String frontendBaseUrl = buildFrontendBaseUrl();
        if (request.getRequestType() == ApprovalRequestType.URGENT_RFQ) {
            UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(frontendBaseUrl)
                    .path("/price-inquiry/" + request.getReferenceId());
            return builder.queryParam("openUrgentApproval", "1").build().toUriString();
        }
        if (request.getRequestType() == ApprovalRequestType.RFQ_CUSTOMER_TRANSFER) {
            return UriComponentsBuilder.fromUriString(frontendBaseUrl)
                    .path("/rfq/" + request.getReferenceId())
                    .queryParam("openCustomerTransferApproval", "1")
                    .build()
                    .toUriString();
        }
        if (request.getRequestType() == ApprovalRequestType.URGENT_READY_PO) {
            return UriComponentsBuilder.fromUriString(frontendBaseUrl)
                    .path("/sales-order/" + request.getReferenceId())
                    .queryParam("openUrgentApproval", "1")
                    .build()
                    .toUriString();
        }
        if (request.getRequestType() == ApprovalRequestType.INVOICE_PAYMENT_TERM) {
            return UriComponentsBuilder.fromUriString(frontendBaseUrl)
                    .path("/invoice/" + request.getReferenceId())
                    .queryParam("openPaymentTermApproval", "1")
                    .build()
                    .toUriString();
        }
        if (request.getRequestType() == ApprovalRequestType.PURCHASE_ORDER_PROOF) {
            return UriComponentsBuilder.fromUriString(frontendBaseUrl)
                    .path("/purchase-order-proof/" + request.getReferenceId())
                    .build()
                    .toUriString();
        }
        return frontendBaseUrl;
    }

    private String buildRejectFormUrl(String token) throws InvalidRequestException {
        return UriComponentsBuilder.fromUriString(buildFrontendBaseUrl())
                .path("/approval-reject")
                .queryParam("token", token)
                .build()
                .toUriString();
    }

    private String buildFrontendBaseUrl() throws InvalidRequestException {
        String loginSuccessUrl = lineConfiguration.getLoginSuccessUrl();
        if (StringUtils.isBlank(loginSuccessUrl)) {
            throw new InvalidRequestException("LINE frontend redirect URL is not configured");
        }
        URI uri = URI.create(loginSuccessUrl);
        return uri.getScheme() + "://" + uri.getAuthority();
    }

    private ApprovalRequestEntity getPendingRequestForEntity(ActivityEntityType entityType, String referenceId)
            throws DataNotFoundException, InvalidRequestException {
        ApprovalRequestEntity request = approvalRequestRepository
                .findFirstByEntityTypeAndReferenceIdAndStatusInOrderByCreatedDateDesc(
                        entityType,
                        referenceId,
                        List.of(ApprovalRequestStatus.PENDING)
                )
                .orElseThrow(() -> new DataNotFoundException("Pending approval request not found."));
        hydrateAuditLogs(request);

        if (request.getStatus() != ApprovalRequestStatus.PENDING) {
            throw new InvalidRequestException("Approval request is not pending.");
        }
        return request;
    }

    private ApprovalRequestEntity getPendingRequestForEntityAndType(ActivityEntityType entityType, String referenceId, ApprovalRequestType requestType) throws DataNotFoundException, InvalidRequestException {
        ApprovalRequestEntity request = approvalRequestRepository.findFirstByEntityTypeAndReferenceIdAndRequestTypeOrderByCreatedDateDesc(entityType, referenceId, requestType)
                .orElseThrow(() -> new DataNotFoundException("Pending approval request not found."));
        hydrateAuditLogs(request);
        if (request.getStatus() != ApprovalRequestStatus.PENDING) throw new InvalidRequestException("Approval request is not pending.");
        return request;
    }

    private ApprovalRequestEntity getApprovalRequestById(Long requestId) throws DataNotFoundException {
        ApprovalRequestEntity request = approvalRequestRepository.findById(requestId)
                .orElseThrow(() -> new DataNotFoundException("Approval request " + requestId + " not found."));
        hydrateAuditLogs(request);
        return request;
    }

    private void hydrateAuditLogs(ApprovalRequestEntity request) {
        if (request == null || request.getId() == null) {
            return;
        }

        List<ApprovalRequestAuditLogEntity> auditLogs =
                approvalRequestAuditLogRepository.findAllByApprovalRequest_IdOrderByCreatedDateAscIdAsc(request.getId());
        request.getAuditLogs().clear();
        request.getAuditLogs().addAll(auditLogs);
    }

    private ApprovalRequestStepEntity getCurrentPendingStep(ApprovalRequestEntity request) throws InvalidRequestException {
        return request.getSteps().stream()
                .filter(step -> step.getStatus() == ApprovalStepStatus.PENDING)
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("Approval step is not pending."));
    }

    private ApprovalRequestStepEntity getStepById(ApprovalRequestEntity request, Long stepId) throws DataNotFoundException {
        return request.getSteps().stream()
                .filter(step -> Objects.equals(step.getId(), stepId))
                .findFirst()
                .orElseThrow(() -> new DataNotFoundException("Approval request step " + stepId + " not found."));
    }

    private void validateUserCanAct(ApprovalRequestStepEntity step, String userId) throws InvalidRequestException, DataNotFoundException {
        UserEntity actorUser = getUserOrThrow(userId);
        if (!isUserAllowedForStep(step, actorUser)) {
            throw new InvalidRequestException("User is not allowed to act on this approval step.");
        }
    }

    private boolean isUserAllowedForStep(ApprovalRequestStepEntity step, UserEntity actorUser) {
        if (step.getApproverUser() != null) {
            if (StringUtils.equals(step.getApproverUser().getId(), actorUser.getId())) {
                return true;
            }
        }
        if (!step.getApproverRoles().isEmpty()) {
            String actorRole = actorUser.getUserRoleEntity() == null ? null : actorUser.getUserRoleEntity().getRoleCode();
            return step.getApproverRoles().stream().anyMatch(role -> StringUtils.equals(role.getRoleCode(), actorRole));
        }
        if (StringUtils.isNotBlank(step.getApproverRoleCode())) {
            return actorUser.getUserRoleEntity() != null
                    && StringUtils.equals(step.getApproverRoleCode(), actorUser.getUserRoleEntity().getRoleCode());
        }
        return false;
    }

    private ZonedDateTime parseDueDate(Object rawDueDate) {
        if (rawDueDate == null || StringUtils.isBlank(String.valueOf(rawDueDate))) {
            return null;
        }
        try {
            return ZonedDateTime.parse(String.valueOf(rawDueDate));
        } catch (Exception exception) {
            log.warn("Cannot parse approval due date {}", rawDueDate);
            return null;
        }
    }

    private List<UserEntity> findApproversByRoles(List<String> roleCodes) {
        return userRepository.findByRoleIn(roleCodes).stream()
                .filter(user -> Status.ACTIVE.equals(user.getStatus()))
                .toList();
    }

    private UserEntity getUserOrThrow(String userId) throws DataNotFoundException {
        return userRepository.findById(userId)
                .orElseThrow(() -> new DataNotFoundException("User " + userId + " not found."));
    }

    private UserEntity getUserOrNull(String userId) {
        if (StringUtils.isBlank(userId)) {
            return null;
        }
        return userRepository.findById(userId).orElse(null);
    }

    private UserEntity resolveOptionalUserByLineUserId(String lineUserId) {
        if (StringUtils.isBlank(lineUserId)) {
            return null;
        }
        return userRepository.findByLineUserId(lineUserId).orElse(null);
    }

    private UserEntity resolveLineActorOrRoleActor(ApprovalRequestStepEntity step, String lineUserId)
            throws InvalidRequestException, DataNotFoundException {
        UserEntity actorUser = userRepository.findByLineUserId(lineUserId)
                .orElseThrow(() -> new InvalidRequestException("LINE user is not bound to any approver."));

        if (!isUserAllowedForStep(step, actorUser)) {
            throw new InvalidRequestException("LINE user is not allowed to act on this approval step.");
        }

        return actorUser;
    }

    private String buildApprovalToken(
            Long requestId,
            Long stepId,
            String action,
            String actorLineUserId,
            String source,
            long expiresInSeconds
    ) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(CLAIM_STEP_ID, stepId);
        claims.put(CLAIM_ACTION, action);
        claims.put("actorLineUserId", actorLineUserId);
        claims.put(CLAIM_SOURCE, source);
        return JwtUtil.generateToken(String.valueOf(requestId), claims, expiresInSeconds);
    }

    private ApprovalTokenClaims parseApprovalToken(String token, String expectedAction) throws InvalidRequestException {
        if (StringUtils.isBlank(token) || !JwtUtil.isValid(token)) {
            throw new InvalidRequestException("Approval token is invalid or expired.");
        }
        String action = JwtUtil.getClaim(token, CLAIM_ACTION);
        if (!StringUtils.equalsIgnoreCase(expectedAction, action)) {
            throw new InvalidRequestException("Approval token action mismatch.");
        }

        try {
            return new ApprovalTokenClaims(
                    Long.valueOf(JwtUtil.getSubject(token)),
                    Long.valueOf(JwtUtil.getClaim(token, CLAIM_STEP_ID)),
                    action,
                    JwtUtil.getClaim(token, "actorLineUserId")
            );
        } catch (Exception exception) {
            throw new InvalidRequestException("Approval token payload is invalid.");
        }
    }

    private ApprovalRequestStepEntity resolveStepByActionKey(String action, String actionKey) throws InvalidRequestException, DataNotFoundException {
        Optional<ApprovalRequestStepEntity> optionalStep;
        if (ACTION_APPROVE.equalsIgnoreCase(action)) {
            optionalStep = approvalRequestStepRepository.findByApproveActionKey(actionKey);
        } else if (ACTION_REJECT.equalsIgnoreCase(action)) {
            optionalStep = approvalRequestStepRepository.findByRejectActionKey(actionKey);
        } else {
            throw new InvalidRequestException("Unsupported approval action.");
        }

        return optionalStep.orElseThrow(() -> new DataNotFoundException("Approval action key not found."));
    }

    private Map<String, String> parsePostbackData(String postbackData) {
        Map<String, String> data = new HashMap<>();
        if (StringUtils.isBlank(postbackData)) {
            return data;
        }
        String[] pairs = postbackData.split("&");
        for (String pair : pairs) {
            String[] keyValue = pair.split("=", 2);
            if (keyValue.length == 2) {
                data.put(keyValue[0], keyValue[1]);
            }
        }
        return data;
    }

    private String generateActionKey() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private Map<String, Object> parsePayload(String payloadJson) {
        if (StringUtils.isBlank(payloadJson)) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(payloadJson, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception exception) {
            log.warn("Cannot parse approval payload json", exception);
            return new LinkedHashMap<>();
        }
    }

    private void recordAudit(
            ApprovalRequestEntity request,
            ApprovalRequestStepEntity step,
            ApprovalAuditEventType eventType,
            UserEntity actorUser,
            String actorLineUserId,
            ApprovalSource source,
            String summary,
            String detailJson,
            String actorId
    ) {
        ApprovalRequestAuditLogEntity entity = new ApprovalRequestAuditLogEntity();
        entity.setApprovalRequest(request);
        entity.setApprovalRequestStep(step);
        entity.setEventType(eventType);
        entity.setActorUser(actorUser);
        entity.setActorLineUserId(actorLineUserId);
        entity.setSource(source);
        entity.setSummary(summary);
        entity.setDetailJson(detailJson);
        String auditActorUserId = actorUser != null ? StringUtils.trimToNull(actorUser.getId()) : null;
        entity.setCreatedBy(auditActorUserId);
        entity.setUpdatedBy(auditActorUserId);
        approvalRequestAuditLogRepository.save(entity);
    }

    private String buildAuditDetail(Map<String, ?> detail) {
        try {
            return objectMapper.writeValueAsString(detail);
        } catch (Exception exception) {
            return null;
        }
    }

    private Map<String, Object> buildMap(Object... entries) {
        Map<String, Object> detail = new LinkedHashMap<>();
        for (int index = 0; index + 1 < entries.length; index += 2) {
            detail.put(String.valueOf(entries[index]), entries[index + 1]);
        }
        return detail;
    }

    private ApprovalRequestDto toDto(ApprovalRequestEntity entity) {
        ApprovalRequestDto dto = new ApprovalRequestDto();
        dto.setId(entity.getId());
        dto.setRequestNo(entity.getRequestNo());
        dto.setEntityType(entity.getEntityType());
        dto.setReferenceId(entity.getReferenceId());
        dto.setRequestType(entity.getRequestType());
        dto.setTemplateCode(entity.getTemplateCode());
        dto.setTitle(entity.getTitle());
        dto.setStatus(entity.getStatus());
        dto.setCurrentStepNo(entity.getCurrentStepNo());
        dto.setRequestedBy(entity.getRequestedBy());
        dto.setRequestedDate(entity.getRequestedDate());
        dto.setRequestReason(entity.getRequestReason());
        dto.setApprovedDate(entity.getApprovedDate());
        dto.setRejectedDate(entity.getRejectedDate());
        dto.setRejectReason(entity.getRejectReason());
        dto.setPayload(parsePayload(entity.getPayloadJson()));
        dto.setSteps(entity.getSteps().stream().map(this::toStepDto).toList());
        dto.setAuditLogs(entity.getAuditLogs().stream().map(this::toAuditDto).toList());
        dto.setCreatedDate(entity.getCreatedDate());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }

    /** Lightweight representation for RFQ lists and pending approval queues; avoids loading steps and audit logs. */
    private ApprovalRequestDto toSummaryDto(ApprovalRequestEntity entity) {
        ApprovalRequestDto dto = new ApprovalRequestDto();
        dto.setId(entity.getId());
        dto.setRequestNo(entity.getRequestNo());
        dto.setEntityType(entity.getEntityType());
        dto.setReferenceId(entity.getReferenceId());
        dto.setRequestType(entity.getRequestType());
        dto.setTemplateCode(entity.getTemplateCode());
        dto.setTitle(entity.getTitle());
        dto.setStatus(entity.getStatus());
        dto.setCurrentStepNo(entity.getCurrentStepNo());
        dto.setRequestedBy(entity.getRequestedBy());
        dto.setRequestedDate(entity.getRequestedDate());
        dto.setRequestReason(entity.getRequestReason());
        dto.setApprovedDate(entity.getApprovedDate());
        dto.setRejectedDate(entity.getRejectedDate());
        dto.setRejectReason(entity.getRejectReason());
        dto.setPayload(parsePayload(entity.getPayloadJson()));
        dto.setCreatedDate(entity.getCreatedDate());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }

    private ApprovalRequestStepDto toStepDto(ApprovalRequestStepEntity entity) {
        ApprovalRequestStepDto dto = new ApprovalRequestStepDto();
        dto.setId(entity.getId());
        dto.setStepNo(entity.getStepNo());
        dto.setApproverUserId(entity.getApproverUser() != null ? entity.getApproverUser().getId() : null);
        dto.setApproverDisplayName(entity.getApproverUser() != null ? entity.getApproverUser().getDisplayName() : null);
        dto.setApproverRoleCode(entity.getApproverRoleCode());
        dto.setApproverRoleCodes(entity.getApproverRoles().stream().map(ApprovalRequestStepRoleEntity::getRoleCode).toList());
        dto.setStatus(entity.getStatus());
        dto.setSentAt(entity.getSentAt());
        dto.setActedAt(entity.getActedAt());
        dto.setActedByUserId(entity.getActedByUser() != null ? entity.getActedByUser().getId() : null);
        dto.setActedByDisplayName(entity.getActedByUser() != null ? entity.getActedByUser().getDisplayName() : null);
        dto.setActedByLineUserId(entity.getActedByLineUserId());
        dto.setActionChannel(entity.getActionChannel());
        dto.setLineMessageId(entity.getLineMessageId());
        dto.setRejectReason(entity.getRejectReason());
        dto.setCreatedDate(entity.getCreatedDate());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }

    private ApprovalRequestAuditLogDto toAuditDto(ApprovalRequestAuditLogEntity entity) {
        ApprovalRequestAuditLogDto dto = new ApprovalRequestAuditLogDto();
        dto.setId(entity.getId());
        dto.setEventType(entity.getEventType());
        dto.setActorUserId(entity.getActorUser() != null ? entity.getActorUser().getId() : null);
        dto.setActorDisplayName(entity.getActorUser() != null ? entity.getActorUser().getDisplayName() : null);
        dto.setActorLineUserId(entity.getActorLineUserId());
        dto.setSource(entity.getSource());
        dto.setSummary(entity.getSummary());
        dto.setDetailJson(entity.getDetailJson());
        dto.setCreatedDate(entity.getCreatedDate());
        return dto;
    }

    private record ApprovalTokenClaims(Long requestId, Long stepId, String action, String actorLineUserId) {
    }
}
