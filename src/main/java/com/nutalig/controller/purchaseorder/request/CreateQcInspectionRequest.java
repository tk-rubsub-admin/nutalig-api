package com.nutalig.controller.purchaseorder.request;
import com.nutalig.constant.QcInspectionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.time.LocalDate;
import java.util.List;
@Data
public class CreateQcInspectionRequest {
    private Long receiptId;
    private String receiptNo;
    @NotNull private LocalDate inspectionDate;
    private Long qcLeadUserId;
    private QcInspectionType inspectionType;
    private Long reinspectionOfId;
    private String remark;
    @NotEmpty @Valid private List<QcInspectionItemRequest> items;
}
