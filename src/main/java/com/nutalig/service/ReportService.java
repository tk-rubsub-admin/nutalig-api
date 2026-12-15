package com.nutalig.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nutalig.constant.ExportFileFormat;
import com.nutalig.constant.ReceiptType;
import com.nutalig.constant.TemplateLanguage;
import com.nutalig.dto.document.*;
import com.nutalig.utils.JasperReportUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.sf.jasperreports.engine.*;
import net.sf.jasperreports.engine.data.JRBeanCollectionDataSource;
import net.sf.jasperreports.engine.JRDataSource;
import net.sf.jasperreports.engine.JREmptyDataSource;
import net.sf.jasperreports.engine.design.JasperDesign;
import net.sf.jasperreports.engine.xml.JRXmlLoader;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.PdfStamper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReportService {

    @JsonIgnoreProperties({"items", "logo"})
    private abstract static class QuotationDocumentParametersMixin {
    }

    private static final String NUTALIG_LOGO = "report/logo_nutalig.jpg";
    private static final String NUTALIG_STAMP = "report/stamp_nutalig.png";
    private static final String SIGNATURE = "report/signature.png";
    private static final String TERM_COND_TEMPLATE_TH = "report/termAndCondition_th.jrxml";
    private static final String TERM_COND_TEMPLATE_EN = "report/termAndCondition_en.jrxml";
    private static final String INVOICE_TEMPLATE = "report/invoice.jrxml";
    private static final String QUOTATION_TEMPLATE_TH = "report/quotation_th.jrxml";
    private static final String QUOTATION_TEMPLATE_EN = "report/quotation_en.jrxml";
    private static final String SALES_ORDER_TEMPLATE = "report/salesOrder_th.jrxml";
    private static final String SALES_ORDER_TEMPLATE_EN = "report/salesOrder_en.jrxml";
    private static final String INVOICE_TEMPLATE_TH = "report/invoice_th.jrxml";
    private static final String INVOICE_TEMPLATE_EN = "report/invoice_en.jrxml";
    private static final String PURCHASE_ORDER_TEMPLATE = "report/purchaseOrder.jrxml";
    private static final String DEPOSIT_RECEIPT_TEMPLATE = "report/depositReceipt.jrxml";
    private static final String DEPOSIT_RECEIPT_TAX_INVOICE_TEMPLATE = "report/depositReceiptTaxInvoice.jrxml";
    private static final String RECEIPT_TEMPLATE = "report/receipt.jrxml";
    private static final String RECEIPT_TAX_INVOICE_TEMPLATE = "report/receiptTaxInvoice.jrxml";
    private static final String CARTON_LABEL_TEMPLATE = "report/cartonLabel.jrxml";
    private static final String NUTALIG_LOGO_V2 = "report/nutalig_new_logo.png";
    private static final String QUOTATION_TEMPLATE_TH_V2 = "report/v2/quotation_th.jrxml";
    private static final String QUOTATION_TEMPLATE_EN_V2 = "report/quotation_en.jrxml";
    private static final String TERM_COND_TEMPLATE_TH_V2 = "report/v2/termAndCondition_th.jrxml";
    private static final String TERM_COND_TEMPLATE_EN_V2 = "report/v2/termAndCondition_en.jrxml";
    private static final String QC_DOC_TEMPLATE = "report/qc_doc.jrxml";

    @Value("${app.report.version:1}")
    private int reportVersion;

    private final ObjectMapper objectMapper;

    /* ======================= PUBLIC APIs ======================= */
    public Object getTermAndConditionDocument(TermAndConditionDocumentDto dto, ExportFileFormat format, TemplateLanguage language) throws Exception {
        Map<String, Object> parameters = new HashMap<>();

        parameters.put("salesName", dto.getSalesName());
        parameters.put("stamp", loadResource(NUTALIG_STAMP));
        parameters.put("signature", loadResource(SIGNATURE));
        parameters.put("bankName", dto.getBankName());
        parameters.put("branchName", dto.getBranchName());
        parameters.put("accountName", dto.getAccountName());
        parameters.put("accountNo", dto.getAccountNo());

        JasperPrint jasperPrint = buildJasperPrint(
                TemplateLanguage.EN.equals(language)
                        ? TERM_COND_TEMPLATE_EN
                        : isReportV2() ? TERM_COND_TEMPLATE_TH_V2 : TERM_COND_TEMPLATE_TH,
                parameters,
                new JREmptyDataSource(1)
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    public Object getQuotationDocument(QuotationDocumentDto dto, ExportFileFormat format, TemplateLanguage language) throws Exception {
        Map<String, Object> parameters = buildQuotationParameters(dto);

        JasperPrint jasperPrint = buildJasperPrint(
                TemplateLanguage.EN.equals(language)
                        ? QUOTATION_TEMPLATE_EN
                        : isReportV2() ? QUOTATION_TEMPLATE_TH_V2 : QUOTATION_TEMPLATE_TH,
                parameters,
                new JRBeanCollectionDataSource(dto.getItems())
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    private Map<String, Object> buildQuotationParameters(QuotationDocumentDto dto) {
        Map<String, Object> parameters = new HashMap<>(objectMapper
                .copy()
                .addMixIn(QuotationDocumentDto.class, QuotationDocumentParametersMixin.class)
                .convertValue(
                dto,
                new TypeReference<Map<String, Object>>() {
                }
        ));

        parameters.put("totalAmount", getNetBeforeVat(dto));
        parameters.put("logo", loadResource(isReportV2() ? NUTALIG_LOGO_V2 : NUTALIG_LOGO));
        return parameters;
    }

    public Object getSalesOrderDocument(SalesOrderDocumentDto dto, ExportFileFormat format, TemplateLanguage language) throws Exception {
        Map<String, Object> parameters = new HashMap<>();

        parameters.put("docNo", dto.getDocNo());
        parameters.put("docDate", dto.getDocDate());
        parameters.put("custName", dto.getCustName());
        parameters.put("custTaxId", dto.getCustTaxId());
        parameters.put("custAddress", dto.getCustAddress());
        parameters.put("custMobileNo", dto.getCustMobileNo());
        parameters.put("quotationNo", dto.getQuotationNo());

        parameters.put("salesId", dto.getSalesId());
        parameters.put("salesName", dto.getSalesName());
        parameters.put("salesNickname", dto.getSalesNickname());
        parameters.put("salesMobileNo", dto.getSalesMobileNo());
        parameters.put("coSalesId", dto.getCoSalesId());

        parameters.put("subTotal", dto.getSubTotal());
        parameters.put("discount", dto.getDiscount());
        parameters.put("freight", dto.getFreight());
        parameters.put("vat", dto.getVat());
        parameters.put("grandTotal", dto.getGrandTotal());
        parameters.put("remark", dto.getRemark());
        parameters.put("thaiBahtText", dto.getThaiBahtText());
        parameters.put("logo", loadResource(isReportV2() ? NUTALIG_LOGO_V2 : NUTALIG_LOGO));
        parameters.put("shipping", dto.getShipping());

        parameters.put("bankName", dto.getBankName());
        parameters.put("accountName", dto.getAccountName());
        parameters.put("accountNo", dto.getAccountNo());
        parameters.put("branchName", dto.getBranchName());

        JasperPrint jasperPrint = buildJasperPrint(
                TemplateLanguage.EN.equals(language) ? SALES_ORDER_TEMPLATE_EN : SALES_ORDER_TEMPLATE,
                parameters,
                new JRBeanCollectionDataSource(dto.getItems())
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    public Object getInvoiceDocument(InvoiceDocumentDto dto, ExportFileFormat format, TemplateLanguage language) throws Exception {
        Map<String, Object> parameters = new HashMap<>();

        parameters.put("docNo", dto.getDocNo());
        parameters.put("docDate", dto.getDocDate());
        parameters.put("custName", dto.getCustName());
        parameters.put("custTaxId", dto.getCustTaxId());
        parameters.put("custAddress", dto.getCustAddress());
        parameters.put("custMobileNo", dto.getCustMobileNo());
        parameters.put("dueDate", dto.getDueDate());
        parameters.put("depositLabel", dto.getDepositLabel());
        parameters.put("depositDate", dto.getDepositDate());
        parameters.put("salesOrderNo", dto.getSalesOrderNo());
        parameters.put("quotationNo", dto.getQuotationNo());

        parameters.put("salesId", dto.getSalesId());
        parameters.put("salesName", dto.getSalesName());
        parameters.put("salesNickname", dto.getSalesNickname());
        parameters.put("salesMobileNo", dto.getSalesMobileNo());
        parameters.put("coSalesId", dto.getCoSalesId());

        parameters.put("referenceNo", dto.getReferenceNo());
        parameters.put("amount", dto.getAmount());
        parameters.put("subTotal", dto.getSubTotal());
        parameters.put("discount", dto.getDiscount());
        parameters.put("freight", dto.getFreight());
        parameters.put("vat", dto.getVat());
        parameters.put("grandTotal", dto.getGrandTotal());
        parameters.put("remark", dto.getRemark());
        parameters.put("thaiBahtText", dto.getThaiBahtText());
        parameters.put("logo", loadResource(isReportV2() ? NUTALIG_LOGO_V2 : NUTALIG_LOGO));

        parameters.put("bankName", dto.getBankName());
        parameters.put("accountName", dto.getAccountName());
        parameters.put("accountNo", dto.getAccountNo());
        parameters.put("branchName", dto.getBranchName());

        JasperPrint jasperPrint = buildJasperPrint(
                TemplateLanguage.EN.equals(language) ? INVOICE_TEMPLATE_EN : INVOICE_TEMPLATE_TH,
                parameters,
                new JRBeanCollectionDataSource(dto.getItems())
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    public Object getQcDocument(QcDocumentDto dto, ExportFileFormat format, TemplateLanguage language) throws Exception {
        Map<String, Object> parameters = new HashMap<>();

        parameters.put("logo", dto.getLogo() != null ? dto.getLogo() : loadResource(NUTALIG_LOGO));
        parameters.put("qcDocNo", dto.getQcDocNo());
        parameters.put("receiveDate", dto.getReceiveDate());
        parameters.put("trackingNo", dto.getTrackingNo());
        parameters.put("poNo", dto.getPoNo());
        parameters.put("goodReceiptNo", dto.getGoodReceiptNo());
        parameters.put("soNo", dto.getSoNo());
        parameters.put("quotationNo", dto.getQuotationNo());
        parameters.put("customerName", dto.getCustomerName());
        parameters.put("salesName", dto.getSalesName());
        parameters.put("qcTeam", dto.getQcTeam());
        parameters.put("qcType", dto.getQcType());
        parameters.put("packingDataSource", new JRBeanCollectionDataSource(
                dto.getPackingItems() == null ? List.of() : dto.getPackingItems()));
        List<QcDocumentDto.DefectType> defectTypes = dto.getQcDefectTypes() == null
                ? List.of() : dto.getQcDefectTypes();
        int splitIndex = Math.min(3, defectTypes.size());
        parameters.put("qcDefectTypesLeft", new ArrayList<>(defectTypes.subList(0, splitIndex)));
        parameters.put("qcDefectTypesRight", new ArrayList<>(defectTypes.subList(splitIndex, defectTypes.size())));

        JasperPrint jasperPrint = buildJasperPrint(
                QC_DOC_TEMPLATE,
                parameters,
                new JRBeanCollectionDataSource(dto.getQcItems() == null ? List.of() : dto.getQcItems())
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    public Object getPurchaseOrderDocument(PurchaseOrderDocumentDto dto, ExportFileFormat format) throws Exception {
        Map<String, Object> parameters = new HashMap<>();

        parameters.put("logo", loadResource(NUTALIG_LOGO_V2));
        parameters.put("supplierName", dto.getSupplierName());
        parameters.put("supplierAddress", dto.getSupplierAddress());
        parameters.put("supplierContact", dto.getSupplierContact());
        parameters.put("supplierContactNo", dto.getSupplierPhone());
        parameters.put("docNo", dto.getDocNo());
        parameters.put("docDate", dto.getDocDate());
        parameters.put("salesName", dto.getSalesName());
        parameters.put("salesMobileNo", dto.getSalesMobileNo());
        parameters.put("accountName", dto.getAccountName());
        parameters.put("bankName", dto.getBankName());
        parameters.put("accountNo", dto.getAccountNo());
        parameters.put("remark", dto.getRemark());
        parameters.put("totalAmount", dto.getTotalAmount());
        parameters.put("discount", dto.getDiscount());
        parameters.put("freight", dto.getFreight());
        parameters.put("subTotal", dto.getSubTotal());
        parameters.put("depositAmount", dto.getDepositAmount());
        parameters.put("paymentTerm", dto.getPaymentTerm());
        parameters.put("vat", dto.getVat());
        parameters.put("grandTotal", dto.getGrandTotal());
        parameters.put("thaiBahtText", dto.getThaiBahtText());
        parameters.put("coSalesId", dto.getCoSalesId());
        parameters.put("salesId", dto.getSalesId());
        parameters.put("shippingType", dto.getShippingType());
        parameters.put("shippingLabel", dto.getShippingLabel());
        parameters.put("shippingLocation", dto.getShippingLocation());
        parameters.put("shippingAddress", dto.getShippingAddress());
        parameters.put("shippingRemark", dto.getShippingRemark());
        parameters.put("carCode", dto.getCarCode());
        parameters.put("procurementName", dto.getProcurementName());
        parameters.put("procurementMobileNo", dto.getProcurementMobileNo());
        parameters.put("leadTime", dto.getLeadTime());
        parameters.put("dueDate", dto.getDueDate());
        parameters.put("salesOrderNo", dto.getSalesOrderNo());

        for (PurchaseOrderItemDocumentDto item : dto.getItems()) {
            item.setImage(preparePurchaseOrderImage(item.getImage(), dto.getDocNo(), item.getNo()));
        }

        JasperPrint jasperPrint = buildJasperPrint(
                PURCHASE_ORDER_TEMPLATE,
                parameters,
                new JRBeanCollectionDataSource(dto.getItems())
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    public Object getCartonLabelDocument(CartonLabelDocumentDto dto, ExportFileFormat format) throws Exception {
        Map<String, Object> parameters = new HashMap<>();
        parameters.put("logo", loadResource(NUTALIG_LOGO_V2));
        parameters.put("purchaseNo", dto.getPurchaseNo());
        parameters.put("salesOrderNo", dto.getSalesOrderNo());
        parameters.put("productName", dto.getProductName());
        parameters.put("spec", dto.getSpec());
        parameters.put("component", dto.getComponent());
        parameters.put("dimension", dto.getDimension());
        parameters.put("weight", dto.getWeight());
        parameters.put("qrCode", dto.getQrCode());
        parameters.put("totalCarton", dto.getTotalCarton());
        parameters.put("qty", dto.getQty());
        JasperPrint jasperPrint = buildJasperPrint(
                CARTON_LABEL_TEMPLATE, parameters, new JREmptyDataSource(1));
        Object exported = exportByFormat(jasperPrint, format);
        if (format == ExportFileFormat.PDF && exported instanceof byte[] pdf) {
            return duplicateCartonLabelOnSameA4Page(pdf);
        }
        return exported;
    }

    private byte[] duplicateCartonLabelOnSameA4Page(byte[] pdf) throws IOException {
        PdfReader reader = new PdfReader(pdf);
        try {
            byte[] originalContent = reader.getPageContent(1);
            byte[] translation = "q\n1 0 0 1 0 -421 cm\n".getBytes(StandardCharsets.US_ASCII);
            byte[] restore = "\nQ\n".getBytes(StandardCharsets.US_ASCII);
            byte[] duplicatedContent = new byte[translation.length + originalContent.length + restore.length];
            System.arraycopy(translation, 0, duplicatedContent, 0, translation.length);
            System.arraycopy(originalContent, 0, duplicatedContent, translation.length, originalContent.length);
            System.arraycopy(restore, 0, duplicatedContent,
                    translation.length + originalContent.length, restore.length);

            byte[] combinedContent = new byte[originalContent.length + duplicatedContent.length];
            System.arraycopy(originalContent, 0, combinedContent, 0, originalContent.length);
            System.arraycopy(duplicatedContent, 0, combinedContent, originalContent.length, duplicatedContent.length);
            reader.setPageContent(1, combinedContent);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            PdfStamper stamper = new PdfStamper(reader, output);
            stamper.close();
            return output.toByteArray();
        } finally {
            reader.close();
        }
    }

    private InputStream preparePurchaseOrderImage(InputStream image, String documentNo, Integer lineNo) {
        if (image == null) {
            return null;
        }

        // The PDF exporter cannot embed every format that ImageIO can decode (for example WebP).
        try (InputStream source = image;
             MemoryCacheImageInputStream imageInput = new MemoryCacheImageInputStream(source)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(imageInput);
            if (!readers.hasNext()) {
                log.warn("Skipping unsupported product image in purchase order {}, line {}", documentNo, lineNo);
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(imageInput, true, true);
                BufferedImage decoded = reader.read(0);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                if (!ImageIO.write(decoded, "png", output)) {
                    throw new IOException("PNG image writer is unavailable");
                }
                return new ByteArrayInputStream(output.toByteArray());
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Skipping unreadable product image in purchase order {}, line {}: {}",
                    documentNo, lineNo, e.getMessage());
            return null;
        }
    }

    public Object getReceiptDocument(ReceiptDocumentDto dto, ExportFileFormat format) throws Exception {
        Map<String, Object> parameters = new HashMap<>();

        parameters.put("reportName", getReceiptName(dto.getReceiptType()));
        parameters.put("docNo", dto.getDocNo());
        parameters.put("docDate", dto.getDocDate());
        parameters.put("custName", dto.getCustName());
        parameters.put("custTaxId", dto.getCustTaxId());
        parameters.put("custAddress", dto.getCustAddress());

        parameters.put("salesId", dto.getSalesId());

        parameters.put("salesOrderNo", dto.getSalesOrderNo());
        parameters.put("invoiceNo", dto.getInvoiceNo());
        parameters.put("amount", dto.getAmount());
        parameters.put("subTotal", dto.getSubTotal());
        parameters.put("discount", dto.getDiscount());
        parameters.put("freight", dto.getFreight());
        parameters.put("vat", dto.getVat());
        parameters.put("grandTotal", dto.getGrandTotal());
        parameters.put("remark", dto.getRemark());
        parameters.put("thaiBahtText", dto.getThaiBahtText());
        parameters.put("logo", loadResource(NUTALIG_LOGO));

        parameters.put("bankName", dto.getBankName());
        parameters.put("accountName", dto.getAccountName());
        parameters.put("accountNo", dto.getAccountNo());

        parameters.put("paymentMethod", dto.getPaymentMethod().name());
        parameters.put("chequeNo", dto.getChequeNo());
        parameters.put("chequeBank", dto.getChequeBank());
        parameters.put("chequeBranch", dto.getChequeBranch());
        parameters.put("chequeDate", dto.getChequeDate());

        JasperPrint jasperPrint = buildJasperPrint(
                RECEIPT_TEMPLATE,
                parameters,
                new JRBeanCollectionDataSource(dto.getItems())
        );

        if (format == ExportFileFormat.PDF) {
            return JasperReportUtil.exportJasperToPdf(jasperPrint);
        }

        if (format == ExportFileFormat.JPG) {
            return exportImages(jasperPrint);
        }

        return null;
    }

    /* ======================= CORE METHODS ======================= */

    private boolean isReportV2() {
        return reportVersion >= 2;
    }

    private BigDecimal getNetBeforeVat(QuotationDocumentDto dto) {
        if (dto.getGrandTotal() != null) {
            return dto.getGrandTotal().subtract(dto.getVat() == null ? BigDecimal.ZERO : dto.getVat());
        }

        BigDecimal subTotal = dto.getSubTotal() == null ? BigDecimal.ZERO : dto.getSubTotal();
        BigDecimal discount = dto.getDiscount() == null ? BigDecimal.ZERO : dto.getDiscount();
        BigDecimal freight = dto.getFreight() == null ? BigDecimal.ZERO : dto.getFreight();
        return subTotal.subtract(discount).max(BigDecimal.ZERO).add(freight);
    }

    private JasperPrint buildJasperPrint(
            String templatePath,
            Map<String, Object> parameters,
            JRDataSource dataSource
    ) throws JRException {

        InputStream template = loadResource(templatePath);
        JasperDesign design = JRXmlLoader.load(template);
        JasperReport report = JasperCompileManager.compileReport(design);

        return JasperFillManager.fillReport(report, parameters, dataSource);
    }

    public byte[] exportPdf(JasperPrint jasperPrint) throws JRException {
        return JasperReportUtil.exportJasperToPdf(jasperPrint);
    }

    public List<byte[]> exportImages(JasperPrint jasperPrint) throws IOException, JRException {
        int pageCount = jasperPrint.getPages().size();
        List<byte[]> images = new ArrayList<>(pageCount);

        float zoom = 300f / 72f; // 300 DPI

        for (int i = 0; i < pageCount; i++) {
            Image image = JasperPrintManager.printPageToImage(jasperPrint, i, zoom);
            BufferedImage bufferedImage = toBufferedImage(image);

            try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                ImageIO.write(bufferedImage, "jpg", baos);
                images.add(baos.toByteArray());
            }
        }
        return images;
    }

    private Object exportByFormat(JasperPrint jasperPrint, ExportFileFormat format)
            throws JRException, IOException {

        return switch (format) {
            case PDF -> JasperReportUtil.exportJasperToPdf(jasperPrint);
            case JPG -> exportImages(jasperPrint);
            default -> throw new IllegalArgumentException("Unsupported format: " + format);
        };
    }

    /* ======================= UTILITIES ======================= */

    private InputStream loadResource(String path) {
        return getClass().getClassLoader().getResourceAsStream(path);
    }

    private BufferedImage toBufferedImage(Image image) {
        BufferedImage bufferedImage = new BufferedImage(
                image.getWidth(null),
                image.getHeight(null),
                BufferedImage.TYPE_INT_RGB
        );

        Graphics2D g2d = bufferedImage.createGraphics();
        g2d.setColor(Color.WHITE);
        g2d.fillRect(0, 0, bufferedImage.getWidth(), bufferedImage.getHeight());
        g2d.drawImage(image, 0, 0, null);
        g2d.dispose();

        return bufferedImage;
    }


    private String getReceiptName(ReceiptType receiptType) {
        return switch (receiptType) {
            case RECEIPT -> "ใบเสร็จรับเงิน/ RECEIPT";
            case DEPOSIT_RECEIPT -> "ใบรับเงินมัดจำ/ DEPOSIT RECEIPT";
            case RECEIPT_TAX_INVOICE -> "ใบเสร็จรับเงิน/ใบกำกับภาษี / RECEIPT/ TAX INVOICE";
            case DEPOSIT_TAX_INVOICE -> "ใบรับเงินมัดจำ/ใบกำกับภาษี / DEPOSIT RECEIPT/ TAX INVOICE";
        };
    }
}
