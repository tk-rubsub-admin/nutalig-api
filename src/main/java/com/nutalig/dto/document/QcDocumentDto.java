package com.nutalig.dto.document;

import lombok.Data;

import java.io.InputStream;
import java.util.List;

@Data
public class QcDocumentDto {
    private InputStream logo;
    private String receiveDate;
    private String qcDocNo;
    private String trackingNo;
    private String poNo;
    private String goodReceiptNo;
    private String soNo;
    private String quotationNo;
    private String customerName;
    private String salesName;
    private String qcTeam;
    private String qcType;
    private List<QcItem> qcItems;
    private List<DefectType> qcDefectTypes;
    private List<PackingItem> packingItems;

    @Data
    public static class QcItem {
        private String qcProduct;
        private String qcTotalQty;
        private String qcDefectQty;
        private String qcDefectType;
        private String qcRemainingQty;
    }

    @Data
    public static class DefectType {
        private String code;
        private String label;
    }

    @Data
    public static class PackingItem {
        private String packingProduct;
        private String packingProductInbox;
        private String packingCartonCount;
        private String packingWeight;
        private String packingBoxSize;
        private String packingTotalQty;
    }
}


