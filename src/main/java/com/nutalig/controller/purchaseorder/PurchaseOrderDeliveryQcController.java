package com.nutalig.controller.purchaseorder;
import com.nutalig.controller.purchaseorder.request.CreateQcInspectionRequest;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.dto.QcInspectionDto;
import com.nutalig.dto.QcAvailableItemDto;
import com.nutalig.service.QcInspectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController @RequiredArgsConstructor
@RequestMapping("/v1/purchase-orders/{id}/deliveries/{deliveryId}/qc-inspections")
public class PurchaseOrderDeliveryQcController {

    private final QcInspectionService inspectionService;

    @PostMapping
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CREATE','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcInspectionDto> create(
            @PathVariable Long deliveryId,
            @Valid @RequestBody CreateQcInspectionRequest request,
            @RequestHeader("userId") String userId)
        throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.create(deliveryId, request, userId));
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW','PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<List<QcInspectionDto>> list(@PathVariable Long deliveryId) throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.list(deliveryId));
    }

    @GetMapping("/available-items")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW','PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<List<QcAvailableItemDto>> availableItems(@PathVariable Long deliveryId, @RequestParam String receiptNo) throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.listAvailableItems(deliveryId, receiptNo));
    }

    @GetMapping("/{inspectionId}")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW','PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<QcInspectionDto> get(@PathVariable Long inspectionId) throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.get(inspectionId));
    }

    @PatchMapping("/{inspectionId}")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CREATE','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcInspectionDto> update(
            @PathVariable Long inspectionId,
            @Valid @RequestBody CreateQcInspectionRequest request,
            @RequestHeader("userId") String userId)
        throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.update(inspectionId, request, userId));
    }

    @PostMapping("/{inspectionId}/submit")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CONFIRM','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcInspectionDto> submit(@PathVariable Long inspectionId, @RequestHeader("userId") String userId) throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.submit(inspectionId, userId));
    }

    @PostMapping("/{inspectionId}/confirm")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CONFIRM','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcInspectionDto> confirm(@PathVariable Long inspectionId, @RequestHeader("userId") String userId) throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.confirm(inspectionId, userId));
    }

    @PostMapping("/{inspectionId}/cancel")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CANCEL','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcInspectionDto> cancel(@PathVariable Long inspectionId, @RequestHeader("userId") String userId) throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.cancel(inspectionId, userId));
    }

}
