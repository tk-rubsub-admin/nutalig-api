package com.nutalig.controller.qc;

import com.nutalig.constant.QcInspectionStatus;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.response.Pageable;
import com.nutalig.dto.QcInspectionDto;
import com.nutalig.service.QcInspectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/qc-inspections")
public class QcInspectionController {
    private final QcInspectionService inspectionService;

    @GetMapping
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW','PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<Pageable<QcInspectionDto>> search(
            @RequestParam(required = false) String inspectionNo,
            @RequestParam(required = false) String receiptNo,
            @RequestParam(required = false) QcInspectionStatus status,
            @RequestParam(required = false) LocalDate inspectionDateStart,
            @RequestParam(required = false) LocalDate inspectionDateEnd,
            @RequestParam(defaultValue = "1") Integer page,
            @RequestParam(defaultValue = "10") Integer size) {
        return new GeneralResponse<>(SUCCESS, inspectionService.search(
                inspectionNo, receiptNo, status, inspectionDateStart, inspectionDateEnd, page, size));
    }

    @GetMapping("/{inspectionId}")
    @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_VIEW','PERM_PURCHASE_ORDER_VIEW')")
    public GeneralResponse<QcInspectionDto> get(@org.springframework.web.bind.annotation.PathVariable Long inspectionId)
            throws Exception {
        return new GeneralResponse<>(SUCCESS, inspectionService.get(inspectionId));
    }
}
