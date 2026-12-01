package com.nutalig.controller.purchaseorder;

import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.dto.GoodReceiptDto;
import com.nutalig.constant.GoodReceiptStatus;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.PurchaseOrderReceivingService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/good-receipts")
public class GoodReceiptController {
    private final PurchaseOrderReceivingService purchaseOrderReceivingService;

    @GetMapping("/{receiptNo}")
    @PreAuthorize("hasAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW')")
    public GeneralResponse<GoodReceiptDto> getGoodReceipt(@PathVariable String receiptNo)
            throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, purchaseOrderReceivingService.getReceipt(receiptNo));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW')")
    public GeneralResponse<com.nutalig.controller.response.Pageable<GoodReceiptDto>> search(
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size,
            @RequestParam(required = false) String receiptNo,
            @RequestParam(required = false) String purchaseOrderNo,
            @RequestParam(required = false) GoodReceiptStatus status,
            @RequestParam(required = false) java.time.LocalDate receivedDateStart,
            @RequestParam(required = false) java.time.LocalDate receivedDateEnd
    ) {
        return new GeneralResponse<>(SUCCESS, purchaseOrderReceivingService.searchReceipts(
                page, size, receiptNo, purchaseOrderNo, status, receivedDateStart, receivedDateEnd));
    }

    @PatchMapping("/{receiptNo}/cancel")
    @PreAuthorize("hasAuthority('PERM_PURCHASE_ORDER_RECEIVE_CANCEL')")
    public GeneralResponse<GoodReceiptDto> cancel(
            @PathVariable String receiptNo,
            @RequestHeader("userId") String userId
    ) throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS,
                purchaseOrderReceivingService.cancelReceipt(receiptNo, userId));
    }
}
