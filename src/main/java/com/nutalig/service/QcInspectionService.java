package com.nutalig.service;

import com.nutalig.constant.*;
import com.nutalig.controller.purchaseorder.request.CreateQcInspectionRequest;
import com.nutalig.controller.purchaseorder.request.QcInspectionItemRequest;
import com.nutalig.controller.purchaseorder.request.QcIssueCaseRequest;
import com.nutalig.dto.QcAvailableItemDto;
import com.nutalig.dto.QcInspectionDto;
import com.nutalig.dto.QcInspectionItemDto;
import com.nutalig.dto.QcIssueCaseDto;
import com.nutalig.entity.*;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.GoodReceiptRepository;
import com.nutalig.repository.PurchaseOrderDeliveryRepository;
import com.nutalig.repository.QcInspectionRepository;
import com.nutalig.repository.QcIssueCaseRepository;
import com.nutalig.repository.UserRepository;
import com.nutalig.utils.EmployeeDisplayNameUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZonedDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class QcInspectionService {
    private final QcInspectionRepository inspectionRepository;
    private final QcIssueCaseRepository issueRepository;
    private final GoodReceiptRepository receiptRepository;
    private final PurchaseOrderDeliveryRepository deliveryRepository;
    private final GeneratedIdSequenceService generatedIdSequenceService;
    private final UserRepository userRepository;

    @Transactional
    public QcInspectionDto create(Long deliveryId, CreateQcInspectionRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        PurchaseOrderDeliveryEntity delivery = findDelivery(deliveryId);
        GoodReceiptEntity receipt = findReceiptForDelivery(request.getReceiptNo(), deliveryId);
        QcInspectionEntity entity = new QcInspectionEntity();
        entity.setInspectionNo(generatedIdSequenceService.getNextIdWithDay(
                BusinessConstant.DocumentPrefix.QC_INSPECTION_PREFIX, 4));
        entity.setDelivery(delivery);
        entity.setReceipt(receipt);
        entity.setInspectionDate(request.getInspectionDate());
        entity.setQcLeadUserId(request.getQcLeadUserId());
        entity.setInspectionType(
                request.getInspectionType() == null ? QcInspectionType.INITIAL : request.getInspectionType());
        entity.setResultStatus(QcResultStatus.PENDING);
        entity.setRemark(request.getRemark());
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);

        if (request.getReinspectionOfId() != null) {
            entity.setReinspectionOf(find(request.getReinspectionOfId()));
        }
        replaceItems(entity, request.getItems(), receipt, null);
        return toDto(inspectionRepository.save(entity));
    }

    @Transactional(readOnly = true)
    public List<QcInspectionDto> list(Long deliveryId) throws DataNotFoundException {
        findDelivery(deliveryId);
        return inspectionRepository.findByDelivery_IdOrderByInspectionDateDescIdDesc(deliveryId).stream().map(this::toDto).toList();
    }

    @Transactional(readOnly = true)
    public Pageable<QcInspectionDto> search(String inspectionNo, String receiptNo, QcInspectionStatus status,
                                            java.time.LocalDate inspectionDateStart, java.time.LocalDate inspectionDateEnd,
                                            Integer page, Integer size) {
        int pageNumber = page == null || page < 1 ? 1 : page;
        int pageSize = size == null || size < 1 ? 10 : Math.min(size, 100);
        Page<QcInspectionEntity> result = inspectionRepository.search(
                blankToNull(inspectionNo), blankToNull(receiptNo), status,
                inspectionDateStart, inspectionDateEnd,
                PageRequest.of(pageNumber - 1, pageSize, Sort.by(Sort.Direction.DESC, "inspectionDate").and(Sort.by(Sort.Direction.DESC, "id"))));
        Page<QcInspectionDto> mapped = result.map(this::toDto);
        Pageable<QcInspectionDto> response = new Pageable<>();
        response.setRecords(mapped.getContent());
        response.setPagination(Pagination.build(mapped));
        return response;
    }

    @Transactional(readOnly = true)
    public List<QcAvailableItemDto> listAvailableItems(Long deliveryId, String receiptNo)
            throws DataNotFoundException, InvalidRequestException {
        findDelivery(deliveryId);
        GoodReceiptEntity receipt = findReceiptForDelivery(receiptNo, deliveryId);
        List<QcAvailableItemDto> result = new ArrayList<>();
        for (GoodReceiptDetailEntity detail : receipt.getDetails()) {
            BigDecimal allocated = inspectionRepository.sumActiveInspectedQuantity(detail.getId(), null);
            BigDecimal received = detail.getReceivedQuantity() == null ? BigDecimal.ZERO : detail.getReceivedQuantity();
            BigDecimal available = received.subtract(allocated == null ? BigDecimal.ZERO : allocated);
            QcAvailableItemDto item = new QcAvailableItemDto();
            item.setGoodReceiptDetailId(detail.getId());
            item.setDeliveryDetailId(detail.getDeliveryDetail().getId());
            item.setProductName(detail.getDeliveryDetail().getProductNameSnapshot());
            item.setComponentName(detail.getDeliveryDetail().getComponentNameSnapshot());
            item.setLotNo(detail.getLotNo());
            item.setReceivedQuantity(received);
            item.setAllocatedQuantity(allocated == null ? BigDecimal.ZERO : allocated);
            item.setAvailableQuantity(available.max(BigDecimal.ZERO));
            result.add(item);
        }
        return result;
    }

    @Transactional(readOnly = true)
    public QcInspectionDto get(Long id) throws DataNotFoundException {
        return toDto(find(id));
    }

    @Transactional
    public QcInspectionDto update(Long id, CreateQcInspectionRequest request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        QcInspectionEntity entity = find(id);
        ensureDraft(entity);
        GoodReceiptEntity receipt = entity.getReceipt();
        if (request.getReceiptNo() != null && !request.getReceiptNo().equals(receipt == null ? null : receipt.getReceiptNo())) {
            throw new InvalidRequestException("Receipt cannot be changed for a QC inspection.");
        }
        entity.setInspectionDate(request.getInspectionDate());
        entity.setQcLeadUserId(request.getQcLeadUserId());
        entity.setRemark(request.getRemark());
        replaceItems(entity, request.getItems(), receipt, entity.getId());
        entity.setUpdatedBy(userId);
        return toDto(inspectionRepository.save(entity));
    }

    @Transactional
    public QcInspectionDto submit(Long id, String userId) throws DataNotFoundException, InvalidRequestException {
        QcInspectionEntity entity = find(id);
        ensureDraft(entity);
        validateItems(entity);
        entity.setStatus(QcInspectionStatus.SUBMITTED);
        entity.setSubmittedBy(userId);
        entity.setSubmittedDate(ZonedDateTime.now());
        entity.setResultStatus(result(entity));
        entity.setUpdatedBy(userId);
        return toDto(inspectionRepository.save(entity));
    }

    @Transactional
    public QcInspectionDto confirm(Long id, String userId) throws DataNotFoundException, InvalidRequestException {
        QcInspectionEntity entity = find(id);
        if (entity.getStatus() != QcInspectionStatus.SUBMITTED) throw new InvalidRequestException("Only SUBMITTED QC inspection can be confirmed.");
        entity.setStatus(QcInspectionStatus.CONFIRMED);
        entity.setConfirmedBy(userId);
        entity.setConfirmedDate(ZonedDateTime.now());
        entity.setResultStatus(result(entity));
        entity.setUpdatedBy(userId);
        return toDto(inspectionRepository.save(entity));
    }

    @Transactional
    public QcInspectionDto cancel(Long id, String userId) throws DataNotFoundException, InvalidRequestException {
        QcInspectionEntity entity = find(id);
        if (entity.getStatus() == QcInspectionStatus.CONFIRMED) throw new InvalidRequestException("Confirmed QC inspection cannot be cancelled.");
        entity.setStatus(QcInspectionStatus.CANCELLED);
        entity.setUpdatedBy(userId);
        return toDto(inspectionRepository.save(entity));
    }

    @Transactional
    public QcIssueCaseDto createIssue(Long itemId, QcIssueCaseRequest request)
            throws DataNotFoundException, InvalidRequestException {
        QcInspectionItemEntity item = findItem(itemId);
        if (item.getInspection().getStatus() == QcInspectionStatus.CANCELLED)
            throw new InvalidRequestException("Cannot add issue to a cancelled QC inspection.");
        QcIssueCaseEntity entity = new QcIssueCaseEntity();
        entity.setInspectionItem(item);
        applyIssue(entity, request);
        return toIssueDto(issueRepository.save(entity));
    }

    @Transactional
    public QcIssueCaseDto updateIssue(Long issueId, QcIssueCaseRequest request)
            throws DataNotFoundException, InvalidRequestException {
        QcIssueCaseEntity entity = issueRepository.findById(issueId)
                .orElseThrow(() -> new DataNotFoundException("QC issue case not found."));
        if (entity.getInspectionItem().getInspection().getStatus() == QcInspectionStatus.CONFIRMED)
            throw new InvalidRequestException("Issue case of a confirmed QC inspection cannot be edited.");
        applyIssue(entity, request);
        return toIssueDto(issueRepository.save(entity));
    }

    @Transactional
    public QcIssueCaseDto closeIssue(Long issueId) throws DataNotFoundException, InvalidRequestException {
        QcIssueCaseEntity entity = issueRepository.findById(issueId)
                .orElseThrow(() -> new DataNotFoundException("QC issue case not found."));
        entity.setClaimStatus(QcClaimStatus.CLOSED);
        if (entity.getClosedDate() == null) entity.setClosedDate(java.time.LocalDate.now());
        return toIssueDto(issueRepository.save(entity));
    }

    private void applyIssue(QcIssueCaseEntity e, QcIssueCaseRequest r) throws InvalidRequestException {
        e.setIssueType(r.getIssueType());
        e.setCause(r.getCause());
        e.setClaimRequired(Boolean.TRUE.equals(r.getClaimRequired()));
        e.setClaimQuantity(r.getClaimQuantity());
        e.setUnitPriceSnapshot(r.getUnitPriceSnapshot());
        e.setDamageAmount(r.getDamageAmount());
        e.setResolution(r.getResolution());
        e.setSupplierNotifiedDate(r.getSupplierNotifiedDate());
        e.setSupplierResponse(r.getSupplierResponse());
        e.setClosedDate(r.getClosedDate());
        e.setRemark(r.getRemark());
        e.setClaimStatus(r.getClaimStatus() == null ? (e.getClaimRequired() ? QcClaimStatus.OPEN : QcClaimStatus.NOT_REQUIRED) : r.getClaimStatus());
        if (!e.getClaimRequired() && e.getClaimStatus() != QcClaimStatus.NOT_REQUIRED)
            throw new InvalidRequestException("claimStatus must be NOT_REQUIRED when claimRequired is false.");
    }

    private QcInspectionItemEntity findItem(Long id) throws DataNotFoundException {
        return inspectionRepository.findByItemId(id).stream().flatMap(i -> i.getItems().stream()).filter(x -> Objects.equals(x.getId(), id)).findFirst().orElseThrow(() -> new DataNotFoundException("QC inspection item not found."));
    }

    private void replaceItems(QcInspectionEntity entity, List<QcInspectionItemRequest> requests, GoodReceiptEntity receipt,
                              Long excludeInspectionId) throws InvalidRequestException {
        if (receipt == null) throw new InvalidRequestException("Receipt is required for a QC inspection.");
        entity.getItems().clear();
        Map<Long, GoodReceiptDetailEntity> details = new HashMap<>();
        receipt.getDetails().forEach(d -> details.put(d.getId(), d));
        Map<Long, BigDecimal> requestedByReceiptDetail = new HashMap<>();
        for (QcInspectionItemRequest request : requests) {
            GoodReceiptDetailEntity receiptDetail = details.get(request.getGoodReceiptDetailId());
            if (receiptDetail == null || receiptDetail.getReceipt().getDelivery().getId() == null
                    || !receiptDetail.getReceipt().getDelivery().getId().equals(entity.getDelivery().getId())) {
                throw new InvalidRequestException("Good receipt detail does not belong to this receipt and delivery.");
            }
            BigDecimal requestedQuantity = nonNegative(request.getInspectedQuantity());
            requestedByReceiptDetail.merge(request.getGoodReceiptDetailId(), requestedQuantity, BigDecimal::add);
            BigDecimal activeQuantity = inspectionRepository.sumActiveInspectedQuantity(
                    request.getGoodReceiptDetailId(), excludeInspectionId);
            BigDecimal availableQuantity = receiptDetail.getReceivedQuantity()
                    .subtract(activeQuantity == null ? BigDecimal.ZERO : activeQuantity);
            if (requestedByReceiptDetail.get(request.getGoodReceiptDetailId()).compareTo(availableQuantity) > 0) {
                throw new InvalidRequestException("Inspected quantity exceeds available quantity for good receipt detail "
                        + request.getGoodReceiptDetailId() + ". Available quantity: " + availableQuantity);
            }
            PurchaseOrderDeliveryDetailEntity detail = receiptDetail.getDeliveryDetail();
            QcInspectionItemEntity item = new QcInspectionItemEntity();
            item.setInspection(entity);
            item.setGoodReceiptDetail(receiptDetail);
            item.setDeliveryDetail(detail);
            item.setPurchaseOrderDetailId(detail.getPurchaseOrderDetail().getId());
            item.setProductNameSnapshot(detail.getProductNameSnapshot());
            item.setComponentNameSnapshot(detail.getComponentNameSnapshot());
            item.setLotNo(request.getLotNo() == null ? receiptDetail.getLotNo() : request.getLotNo());
            item.setQuantityReceivedSnapshot(receiptDetail.getReceivedQuantity());
            item.setInspectedQuantity(request.getInspectedQuantity());
            item.setPassQuantity(request.getPassQuantity());
            item.setNgQuantity(request.getNgQuantity());
            item.setHoldQuantity(request.getHoldQuantity());
            item.setLostQuantity(request.getLostQuantity());
            item.setUsableQuantity(request.getPassQuantity());
            item.setRemark(request.getRemark());
            item.setUnitPrice(detail.getPurchaseOrderDetail().getSupplierUnitPrice());
            item.setCurrency(
                    detail.getPurchaseOrderDetail().getSupplierCurrency() == null ? null : detail.getPurchaseOrderDetail().getSupplierCurrency().name());
            item.setQcResult(QcResultStatus.PENDING);
            item.setDefectPercentage(percent(request.getNgQuantity(), request.getInspectedQuantity()));
            item.setDamageAmount(request.getNgQuantity().multiply(item.getUnitPrice() == null ? BigDecimal.ZERO : item.getUnitPrice()));
            entity.getItems().add(item);
        }
    }

    private void validateItems(QcInspectionEntity entity) throws InvalidRequestException {
        if (entity.getItems().isEmpty()) throw new InvalidRequestException("QC inspection must contain at least one item.");
        for (QcInspectionItemEntity i : entity.getItems()) {
            BigDecimal total = i.getPassQuantity().add(i.getNgQuantity()).add(i.getHoldQuantity()).add(i.getLostQuantity());
            if (i.getInspectedQuantity().compareTo(total) != 0)
                throw new InvalidRequestException("Inspected quantity must equal pass + NG + hold + lost.");
            if (i.getQuantityReceivedSnapshot() != null && i.getInspectedQuantity().compareTo(i.getQuantityReceivedSnapshot()) > 0)
                throw new InvalidRequestException("Inspected quantity cannot exceed received quantity.");
        }
    }

    private QcResultStatus itemResult(QcInspectionItemRequest r) {
        if (r.getLostQuantity().signum() > 0) return QcResultStatus.LOSS;
        if (r.getHoldQuantity().signum() > 0) return QcResultStatus.HOLD;
        if (r.getNgQuantity().signum() > 0) return r.getPassQuantity().signum() > 0 ? QcResultStatus.PARTIAL_PASS : QcResultStatus.NG;
        return QcResultStatus.PASS;
    }

    private QcResultStatus result(QcInspectionEntity e) {
        boolean pass = false, issue = false, hold = false, loss = false;
        for (QcInspectionItemEntity i : e.getItems()) {
            pass |= i.getPassQuantity().signum() > 0;
            issue |= i.getNgQuantity().signum() > 0;
            hold |= i.getHoldQuantity().signum() > 0;
            loss |= i.getLostQuantity().signum() > 0;
        }
        if (loss) return QcResultStatus.LOSS;
        if (hold) return QcResultStatus.HOLD;
        if (issue && pass) return QcResultStatus.PARTIAL_PASS;
        if (issue) return QcResultStatus.NG;
        return QcResultStatus.PASS;
    }

    private BigDecimal percent(BigDecimal n, BigDecimal d) {
        return d.signum() == 0 ? BigDecimal.ZERO : n.multiply(BigDecimal.valueOf(100)).divide(d, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal nonNegative(BigDecimal value) throws InvalidRequestException {
        if (value == null || value.signum() < 0) throw new InvalidRequestException("Inspected quantity must be zero or greater.");
        return value;
    }

    private void ensureDraft(QcInspectionEntity e) throws InvalidRequestException {
        if (e.getStatus() != QcInspectionStatus.DRAFT) throw new InvalidRequestException("Only DRAFT QC inspection can be edited.");
    }

    private QcInspectionEntity find(Long id) throws DataNotFoundException {
        return inspectionRepository.findById(id).orElseThrow(() -> new DataNotFoundException("QC inspection not found."));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private PurchaseOrderDeliveryEntity findDelivery(Long id) throws DataNotFoundException {
        return deliveryRepository.findById(id).orElseThrow(() -> new DataNotFoundException("Purchase order delivery not found."));
    }

    private GoodReceiptEntity findReceiptForDelivery(String receiptNo, Long deliveryId) throws DataNotFoundException, InvalidRequestException {
        if (receiptNo == null || receiptNo.isBlank()) throw new InvalidRequestException("Receipt number is required for a QC inspection.");
        GoodReceiptEntity receipt = receiptRepository.findById(receiptNo)
                .orElseThrow(() -> new DataNotFoundException("Good receipt " + receiptNo + " not found."));
        if (receipt.getDelivery() == null || !deliveryId.equals(receipt.getDelivery().getId()))
            throw new InvalidRequestException("Good receipt does not belong to this delivery.");
        return receipt;
    }

    private QcInspectionDto toDto(QcInspectionEntity e) {
        QcInspectionDto d = new QcInspectionDto();
        d.setId(e.getId());
        d.setInspectionNo(e.getInspectionNo());
        d.setPurchaseOrderNo(e.getDelivery().getPurchaseOrder().getPurchaseOrderNo());
        d.setDeliveryId(e.getDelivery().getId());
        d.setDeliveryNo(e.getDelivery().getDeliveryNo());
        d.setReceiptNo(e.getReceipt() == null ? null : e.getReceipt().getReceiptNo());
        d.setInspectionDate(e.getInspectionDate());
        d.setQcLeadUserId(e.getQcLeadUserId());
        d.setInspectionType(e.getInspectionType());
        d.setReinspectionOfId(e.getReinspectionOf() == null ? null : e.getReinspectionOf().getId());
        d.setStatus(e.getStatus());
        d.setResultStatus(e.getResultStatus());
        d.setCreatedByDisplayName(createdByDisplayName(e.getCreatedBy()));
        d.setSummary(e.getSummary());
        d.setRemark(e.getRemark());
        d.setSubmittedBy(e.getSubmittedBy());
        d.setSubmittedDate(e.getSubmittedDate());
        d.setConfirmedBy(e.getConfirmedBy());
        d.setConfirmedDate(e.getConfirmedDate());
        d.setItems(e.getItems().stream().map(this::toItemDto).toList());
        return d;
    }

    private String createdByDisplayName(String userId) {
        if (userId == null || userId.isBlank()) return null;
        UserEntity user = userRepository.findById(userId).orElse(null);
        if (user == null) return userId;
        String employeeName = EmployeeDisplayNameUtil.format(user.getEmployeeEntity());
        if (employeeName != null && !employeeName.isBlank()) return employeeName;
        if (user.getDisplayName() != null && !user.getDisplayName().isBlank()) return user.getDisplayName();
        if (user.getUsername() != null && !user.getUsername().isBlank()) return user.getUsername();
        return userId;
    }

    private QcInspectionItemDto toItemDto(QcInspectionItemEntity e) {
        QcInspectionItemDto d = new QcInspectionItemDto();
        d.setId(e.getId());
        d.setGoodReceiptDetailId(e.getGoodReceiptDetail() == null ? null : e.getGoodReceiptDetail().getId());
        d.setDeliveryDetailId(e.getDeliveryDetail().getId());
        d.setPurchaseOrderDetailId(e.getPurchaseOrderDetailId());
        d.setProductName(e.getProductNameSnapshot());
        d.setComponentName(e.getComponentNameSnapshot());
        d.setLotNo(e.getLotNo());
        d.setQuantityReceived(e.getQuantityReceivedSnapshot());
        d.setInspectedQuantity(e.getInspectedQuantity());
        d.setPassQuantity(e.getPassQuantity());
        d.setNgQuantity(e.getNgQuantity());
        d.setHoldQuantity(e.getHoldQuantity());
        d.setLostQuantity(e.getLostQuantity());
        d.setUsableQuantity(e.getUsableQuantity());
        d.setDefectPercentage(e.getDefectPercentage());
        d.setUnitPrice(e.getUnitPrice());
        d.setCurrency(e.getCurrency());
        d.setDamageAmount(e.getDamageAmount());
        d.setQcResult(e.getQcResult());
        d.setRemark(e.getRemark());
        d.setIssues(e.getIssues().stream().map(this::toIssueDto).toList());
        return d;
    }

    private QcIssueCaseDto toIssueDto(QcIssueCaseEntity e) {
        QcIssueCaseDto d = new QcIssueCaseDto();
        d.setId(e.getId());
        d.setInspectionItemId(e.getInspectionItem().getId());
        d.setIssueType(e.getIssueType());
        d.setCause(e.getCause());
        d.setClaimRequired(e.getClaimRequired());
        d.setClaimQuantity(e.getClaimQuantity());
        d.setUnitPriceSnapshot(e.getUnitPriceSnapshot());
        d.setDamageAmount(e.getDamageAmount());
        d.setResolution(e.getResolution());
        d.setClaimStatus(e.getClaimStatus());
        d.setSupplierNotifiedDate(e.getSupplierNotifiedDate());
        d.setSupplierResponse(e.getSupplierResponse());
        d.setClosedDate(e.getClosedDate());
        d.setRemark(e.getRemark());
        return d;
    }
}
