package com.nutalig.controller.qc;
import com.nutalig.controller.purchaseorder.request.QcIssueCaseRequest;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.dto.QcIssueCaseDto;
import com.nutalig.service.QcInspectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController @RequiredArgsConstructor @RequestMapping("/v1/qc-issue-cases")
public class QcIssueCaseController {
    private final QcInspectionService service;
    @PostMapping("/items/{itemId}") @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CREATE','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcIssueCaseDto> create(@PathVariable Long itemId, @Valid @RequestBody QcIssueCaseRequest request) throws Exception { return new GeneralResponse<>(SUCCESS, service.createIssue(itemId, request)); }
    @PatchMapping("/{issueId}") @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CREATE','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcIssueCaseDto> update(@PathVariable Long issueId, @Valid @RequestBody QcIssueCaseRequest request) throws Exception { return new GeneralResponse<>(SUCCESS, service.updateIssue(issueId, request)); }
    @PostMapping("/{issueId}/close") @PreAuthorize("hasAnyAuthority('PERM_PURCHASE_ORDER_RECEIVE_CONFIRM','PERM_PURCHASE_ORDER_EDIT')")
    public GeneralResponse<QcIssueCaseDto> close(@PathVariable Long issueId) throws Exception { return new GeneralResponse<>(SUCCESS, service.closeIssue(issueId)); }
}
