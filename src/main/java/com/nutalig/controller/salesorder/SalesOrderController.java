package com.nutalig.controller.salesorder;

import com.nutalig.constant.ExportFileFormat;
import com.nutalig.constant.TemplateLanguage;
import com.nutalig.controller.request.DocumentRequest;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.rfq.request.RequestUrgentRfqApproveRequest;
import com.nutalig.controller.salesorder.request.CreateSalesOrderRequest;
import com.nutalig.controller.salesorder.request.CancelSalesOrderRequest;
import com.nutalig.controller.salesorder.request.RejectUrgentSalesOrderRequest;
import com.nutalig.controller.salesorder.request.RequestReadyPoApproveRequest;
import com.nutalig.controller.salesorder.request.SearchSalesOrderRequest;
import com.nutalig.controller.salesorder.request.UpdateSalesOrderRequest;
import com.nutalig.controller.salesorder.request.ReplacePaymentPlanRequest;
import com.nutalig.controller.salesorder.response.CreateSalesOrderResponse;
import com.nutalig.dto.SalesOrderDto;
import com.nutalig.dto.SalesOrderPaymentScheduleDto;
import com.nutalig.dto.PurchaseOrderTimelineDto;
import com.nutalig.dto.document.DownloadDocumentDto;
import com.nutalig.entity.SalesOrderEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.SalesOrderService;
import com.nutalig.service.PurchaseOrderService;
import com.nutalig.service.SalesOrderPaymentScheduleService;
import com.nutalig.service.InvoiceService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@Slf4j
@RestController
@RequestMapping("/v1/sales-orders")
public class SalesOrderController {

    private final SalesOrderService salesOrderService;
    private final PurchaseOrderService purchaseOrderService;
    private final SalesOrderPaymentScheduleService salesOrderPaymentScheduleService;
    private final InvoiceService invoiceService;

    @Autowired
    public SalesOrderController(
            SalesOrderService salesOrderService,
            PurchaseOrderService purchaseOrderService,
            SalesOrderPaymentScheduleService salesOrderPaymentScheduleService,
            InvoiceService invoiceService
    ) {
        this.salesOrderService = salesOrderService;
        this.purchaseOrderService = purchaseOrderService;
        this.salesOrderPaymentScheduleService = salesOrderPaymentScheduleService;
        this.invoiceService = invoiceService;
    }

    public SalesOrderController(SalesOrderService salesOrderService, PurchaseOrderService purchaseOrderService) {
        this(salesOrderService, purchaseOrderService, null, null);
    }

    @PostMapping("/search")
    public GeneralResponse<Pageable<SalesOrderDto>> searchSalesOrders(
            @RequestBody(required = false) SearchSalesOrderRequest request,
            @Valid PageableRequest pageableRequest
    ) {
        log.info("=== Start search sales orders ===");

        Pageable<SalesOrderDto> response = salesOrderService.searchSalesOrders(request, pageableRequest);

        log.info("=== End search sales orders ===");
        return new GeneralResponse<>(SUCCESS, response);
    }

    @PostMapping("/export")
    public ResponseEntity<byte[]> exportSalesOrders(
            @RequestBody(required = false) SearchSalesOrderRequest request
    ) {
        log.info("=== Start export sales orders ===");
        byte[] content = salesOrderService.exportSalesOrders(request);
        log.info("=== End export sales orders ===");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"sales-order-export.xlsx\"")
                .body(content);
    }

    @PostMapping
    public GeneralResponse<CreateSalesOrderResponse> createSalesOrder(
            @RequestBody CreateSalesOrderRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        log.info("=== Start create sales order ===");

        SalesOrderEntity salesOrder = salesOrderService.createSalesOrder(request, userId);

        log.info("=== End create sales order {} ===", salesOrder.getSalesOrderNo());
        return new GeneralResponse<>(SUCCESS, new CreateSalesOrderResponse(salesOrder.getSalesOrderNo()));
    }

    @GetMapping
    public GeneralResponse<SalesOrderDto> getSalesOrderById(@RequestParam(name = "id") String id) throws DataNotFoundException {
        log.info("=== Start get sales order by id {} ===", id);

        SalesOrderDto response = salesOrderService.getSalesOrderById(id);

        log.info("=== End get sales order by id {} ===", id);
        return new GeneralResponse<>(SUCCESS, response);
    }

    @GetMapping("/{id}/procurement-ready")
    public GeneralResponse<Boolean> checkProcurementReady(
            @PathVariable(name = "id") String id
    ) throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, invoiceService.canSalesOrderBecomeReadyForProcurement(id));
    }

    @PatchMapping("/{id}/procurement-ready")
    public GeneralResponse<Void> markProcurementReady(
            @PathVariable(name = "id") String id,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        invoiceService.markSalesOrderReadyForProcurement(id, userId);
        return new GeneralResponse<>(SUCCESS);
    }

    @GetMapping("/{id}/payment-schedules")
    public GeneralResponse<java.util.List<SalesOrderPaymentScheduleDto>> getPaymentSchedules(
            @PathVariable(name = "id") String id) throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, salesOrderPaymentScheduleService.getSchedules(id));
    }

    @PutMapping("/{id}/payment-schedule-plan")
    public GeneralResponse<SalesOrderDto> replacePaymentPlan(
            @PathVariable(name = "id") String id,
            @Valid @RequestBody ReplacePaymentPlanRequest request)
            throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, salesOrderService.replacePaymentPlan(id, request));
    }

    @GetMapping("/{id}/production-timelines")
    public GeneralResponse<java.util.List<PurchaseOrderTimelineDto>> getProductionTimelines(
            @PathVariable(name = "id") String id,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS,
                purchaseOrderService.getProductionTimelinesBySalesOrder(id, userId));
    }

    @PatchMapping("/{id}")
    public GeneralResponse<SalesOrderDto> updateSalesOrder(
            @PathVariable(name = "id") String id,
            @RequestBody UpdateSalesOrderRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        log.info("=== Start update sales order {} ===", id);

        SalesOrderDto response = salesOrderService.updateSalesOrder(id, request, userId);

        log.info("=== End update sales order {} ===", id);
        return new GeneralResponse<>(SUCCESS, response);
    }

    @PatchMapping("/{id}/cancel")
    public GeneralResponse<SalesOrderDto> cancelSalesOrder(
            @PathVariable(name = "id") String id,
            @RequestBody CancelSalesOrderRequest request,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        log.info("=== Start cancel sales order {} ===", id);
        SalesOrderDto response = salesOrderService.cancelSalesOrder(id, request, userId);
        log.info("=== End cancel sales order {} ===", id);
        return new GeneralResponse<>(SUCCESS, response);
    }

    @PostMapping(path = "/{id}/attachments", consumes = "multipart/form-data")
    public GeneralResponse<SalesOrderDto> addAttachments(
            @PathVariable(name = "id") String id,
            @RequestPart("attachments") java.util.List<MultipartFile> attachments,
            @RequestHeader("userId") String userId
    ) throws Exception {
        log.info("=== Start add sales order attachments {} ===", id);

        SalesOrderDto response = salesOrderService.addAttachments(id, attachments, userId);

        log.info("=== End add sales order attachments {} ===", id);
        return new GeneralResponse<>(SUCCESS, response);
    }

    @DeleteMapping("/{id}/attachments/{attachmentId}")
    public GeneralResponse<SalesOrderDto> deleteAttachment(
            @PathVariable(name = "id") String id,
            @PathVariable(name = "attachmentId") Long attachmentId,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        log.info("=== Start delete sales order attachment {} from {} ===", attachmentId, id);

        SalesOrderDto response = salesOrderService.deleteAttachment(id, attachmentId, userId);

        log.info("=== End delete sales order attachment {} from {} ===", attachmentId, id);
        return new GeneralResponse<>(SUCCESS, response);
    }

    @GetMapping("/document")
    public ResponseEntity<DownloadDocumentDto> getSalesOrderDocumentById(
            @RequestParam(name = "id") String id,
            @RequestParam(name = "format") ExportFileFormat format,
            @RequestParam(name = "lang", defaultValue = "TH") TemplateLanguage lang,
            @RequestParam(name = "isOriginal") Boolean isOriginal,
            @RequestParam(name = "isCopy") Boolean isCopy
    ) throws Exception {
        log.info("=== Start download sales order document ===");

        DownloadDocumentDto doc = salesOrderService.getSalesOrderDocumentById(
                id,
                new DocumentRequest(format, lang, isOriginal, isCopy)
        );

        if (doc == null || doc.getFiles() == null || doc.getFiles().isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        log.info("=== End download quotation document ===");
        return ResponseEntity.ok(doc);
    }

    @PostMapping("/{id}/request-urgent-approve")
    public GeneralResponse requestUrgentApprove(
            @PathVariable("id") String id,
            @RequestBody(required = false) RequestReadyPoApproveRequest request,
            @RequestHeader("userId") String userId
    ) throws Exception {
        log.info("=== Start request urgent approve for rfq {} by {}", id, userId);

        salesOrderService.createUrgentApprovalRequest(id, request, userId);

        log.info("=== end request urgent approve for rfq {} ===", id);
        return new GeneralResponse<>(SUCCESS);
    }

    @PostMapping("/{id}/approve-urgent")
    public GeneralResponse approveUrgentRequest(
            @PathVariable("id") String id,
            @RequestHeader("userId") String userId
    ) throws Exception {
        log.info("=== Start approve urgent sales order {} by {} ===", id, userId);

        salesOrderService.approveUrgentRequest(id, userId);

        log.info("=== End approve urgent sales order {} ===", id);
        return new GeneralResponse<>(SUCCESS);
    }

    @PostMapping("/{id}/reject-urgent")
    public GeneralResponse rejectUrgentRequest(
            @PathVariable("id") String id,
            @RequestBody(required = false) RejectUrgentSalesOrderRequest request,
            @RequestHeader("userId") String userId
    ) throws Exception {
        log.info("=== Start reject urgent sales order {} by {} ===", id, userId);

        salesOrderService.rejectUrgentRequest(id, request, userId);

        log.info("=== End reject urgent sales order {} ===", id);
        return new GeneralResponse<>(SUCCESS);
    }


}
