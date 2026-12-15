package com.nutalig.dto;
import com.nutalig.constant.*;
import lombok.Data;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.List;
@Data
public class QcInspectionDto {
    private Long id; private String inspectionNo; private String purchaseOrderNo; private Long deliveryId; private String deliveryNo;
    private String receiptNo; private LocalDate inspectionDate; private Long qcLeadUserId;
    private QcInspectionType inspectionType; private Long reinspectionOfId; private QcInspectionStatus status;
    private QcResultStatus resultStatus; private String summary; private String remark;
    private String createdByDisplayName;
    private String submittedBy; private ZonedDateTime submittedDate; private String confirmedBy; private ZonedDateTime confirmedDate;
    private List<QcInspectionItemDto> items;
}
