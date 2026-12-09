package com.nutalig.service;

import com.nutalig.constant.*;
import com.nutalig.controller.billing.request.*;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.*;
import com.nutalig.dto.*;
import com.nutalig.entity.*;
import com.nutalig.exception.*;
import com.nutalig.mapper.CustomerMapper;
import com.nutalig.repository.*;
import com.nutalig.utils.DateUtil;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.*;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import com.nutalig.dto.document.DownloadDocumentDto;
import com.lowagie.text.Document;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;

@Service @RequiredArgsConstructor
public class BillingService {
    private final BillingRepository billingRepository; private final BillingInvoiceRepository billingInvoiceRepository;
    private final InvoiceRepository invoiceRepository; private final CustomerRepository customerRepository;
    private final CustomerBillingProfileRepository profileRepository; private final UserRepository userRepository;
    private final GeneratedIdSequenceService sequenceService; private final CustomerMapper customerMapper;

    @Transactional(rollbackFor=Exception.class)
    public BillingEntity create(CreateBillingRequest request, String userId) throws Exception {
        if (request==null || StringUtils.isBlank(request.getCustomerId()) || request.getInvoiceNos()==null || request.getInvoiceNos().isEmpty()) throw new InvalidRequestException("customerId and invoiceNos are required");
        CustomerEntity customer=customerRepository.findById(request.getCustomerId()).orElseThrow(()->new DataNotFoundException("Customer not found"));
        UserEntity user=userRepository.findById(userId).orElseThrow(()->new DataNotFoundException("User not found"));
        CustomerBillingProfileEntity profile=request.getBillingProfileId()==null?null:profileRepository.findById(request.getBillingProfileId()).orElseThrow(()->new DataNotFoundException("Billing profile not found"));
        if(profile!=null && !customer.getId().equals(profile.getCustomer().getId())) throw new InvalidRequestException("Billing profile belongs to another customer");
        BillingEntity b=new BillingEntity(); b.setBillingNo(sequenceService.getNextIdWithMonth(BusinessConstant.DocumentPrefix.BILLING_PREFIX,4));
        b.setCustomer(customer); b.setBillingProfile(profile); b.setDocDate(request.getDocDate()==null?LocalDate.now(DateUtil.getTimeZone()):request.getDocDate()); b.setDueDate(request.getDueDate()); b.setStatus(BillingStatus.DRAFT); b.setDiscount(request.getDiscount()); b.setRemark(StringUtils.trimToNull(request.getRemark())); b.setCreatedBy(user); b.setUpdatedBy(user); b.setCreatedDate(ZonedDateTime.now(DateUtil.getTimeZone())); b.setUpdatedDate(b.getCreatedDate());
        applyProfile(b, profile, customer); replaceInvoices(b, request.getInvoiceNos(), customer); calculate(b); return billingRepository.save(b);
    }

    @Transactional(rollbackFor=Exception.class)
    public BillingDto update(String no, UpdateBillingRequest request, String userId) throws Exception {
        BillingEntity b=find(no); if(b.getStatus()!=BillingStatus.DRAFT) throw new InvalidRequestException("Only DRAFT billing can be edited");
        UserEntity user=userRepository.findById(userId).orElseThrow(()->new DataNotFoundException("User not found"));
        if(request.getDocDate()!=null)b.setDocDate(request.getDocDate()); if(request.getDueDate()!=null)b.setDueDate(request.getDueDate()); if(request.getRemark()!=null)b.setRemark(StringUtils.trimToNull(request.getRemark()));
        if(request.getInvoiceNos()!=null){ b.getInvoices().clear(); replaceInvoices(b,request.getInvoiceNos(),b.getCustomer()); }
        b.setUpdatedBy(user); calculate(b); return map(billingRepository.save(b));
    }

    @Transactional public BillingDto issue(String no,String userId) throws Exception { BillingEntity b=find(no); if(b.getStatus()!=BillingStatus.DRAFT)throw new InvalidRequestException("Only DRAFT billing can be issued"); UserEntity u=userRepository.findById(userId).orElseThrow(()->new DataNotFoundException("User not found")); if(b.getInvoices().isEmpty())throw new InvalidRequestException("Billing must contain at least one invoice"); b.setStatus(BillingStatus.ISSUED); b.setIssuedBy(u); b.setIssuedDate(ZonedDateTime.now(DateUtil.getTimeZone())); calculate(b); return map(billingRepository.save(b)); }
    @Transactional public BillingDto cancel(String no,CancelBillingRequest req,String userId) throws Exception { BillingEntity b=find(no); if(b.getStatus()==BillingStatus.CANCELLED)throw new InvalidRequestException("Billing is already cancelled"); UserEntity u=userRepository.findById(userId).orElseThrow(()->new DataNotFoundException("User not found")); b.setStatus(BillingStatus.CANCELLED); b.setCancelReason(req==null?null:StringUtils.trimToNull(req.getReason())); b.setCancelledBy(u.getId()); b.setCancelledDate(ZonedDateTime.now(DateUtil.getTimeZone())); b.setUpdatedBy(u); return map(billingRepository.save(b)); }
    @Transactional(readOnly=true) public BillingDto get(String no) throws Exception { return map(find(no)); }
    @Transactional(readOnly=true) public DownloadDocumentDto document(String no) throws Exception { BillingDto b=get(no); ByteArrayOutputStream out=new ByteArrayOutputStream(); Document pdf=new Document(); PdfWriter.getInstance(pdf,out); pdf.open(); pdf.add(new Paragraph("ใบวางบิล / BILLING")); pdf.add(new Paragraph("เลขที่: "+b.getBillingNo())); pdf.add(new Paragraph("วันที่: "+b.getDocDate()+"    ครบกำหนด: "+(b.getDueDate()==null?"-":b.getDueDate()))); pdf.add(new Paragraph("ลูกค้า: "+(b.getCustomerNameSnapshot()==null?b.getCustomerId():b.getCustomerNameSnapshot()))); for(BillingInvoiceDto i:b.getInvoices()) pdf.add(new Paragraph(i.getInvoiceNo()+"  "+i.getGrandTotal()+"  คงเหลือ "+i.getOutstandingTotal())); pdf.add(new Paragraph("ยอดรวม: "+b.getGrandTotal()+"    คงเหลือ: "+b.getOutstandingTotal())); pdf.close(); DownloadDocumentDto result=new DownloadDocumentDto(); result.setBaseFileName(b.getBillingNo()); result.setFormat(ExportFileFormat.PDF); result.setFiles(List.of(new DownloadDocumentDto.FileItem(b.getBillingNo()+".pdf",Base64.getEncoder().encodeToString(out.toByteArray()),"application/pdf"))); return result; }
    @Transactional(readOnly=true) public com.nutalig.controller.response.Pageable<BillingDto> search(com.nutalig.controller.billing.request.SearchBillingRequest r, PageableRequest p){ if(p.getPage()==null)p.setPage(1); if(p.getSize()==null)p.setSize(20); if(p.getSortBy()==null){p.setSortBy("docDate");p.setSortDirection(Sort.Direction.DESC);} Page<BillingDto> page=billingRepository.findAll(spec(r),p.build()).map(this::map); com.nutalig.controller.response.Pageable<BillingDto> out=new com.nutalig.controller.response.Pageable<>();out.setRecords(page.getContent());out.setPagination(Pagination.build(page));return out; }

    private BillingEntity find(String no)throws DataNotFoundException{return billingRepository.findById(no).orElseThrow(()->new DataNotFoundException("Billing "+no+" not found"));}
    private void replaceInvoices(BillingEntity b,List<String> nos,CustomerEntity customer)throws Exception { Set<String> unique=new LinkedHashSet<>(nos); if(unique.size()!=nos.size())throw new InvalidRequestException("Duplicate invoice"); for(String no:unique){InvoiceEntity i=invoiceRepository.findById(no).orElseThrow(()->new DataNotFoundException("Invoice "+no+" not found")); if(i.getCustomer()==null||!customer.getId().equals(i.getCustomer().getId()))throw new InvalidRequestException("Invoice customer mismatch"); if(!EnumSet.of(InvoiceStatus.ISSUED,InvoiceStatus.PARTIALLY_PAID).contains(i.getStatus())||n(i.getOutstandingTotal()).compareTo(BigDecimal.ZERO)<=0)throw new InvalidRequestException("Invoice "+no+" is not available for billing"); boolean usedByOther=billingRepository.findActiveByInvoiceNo(no).stream().anyMatch(existing->!existing.getBillingNo().equals(b.getBillingNo())); if(usedByOther)throw new InvalidRequestException("Invoice "+no+" is already in an active billing"); if(b.getCurrency()!=null&&b.getCurrency()!=i.getCurrency())throw new InvalidRequestException("Invoice currency mismatch"); if(b.getCurrency()==null)b.setCurrency(i.getCurrency()); BillingInvoiceEntity x=new BillingInvoiceEntity();x.setInvoice(i);x.setInvoiceDocDateSnapshot(i.getDocDate());x.setInvoiceDueDateSnapshot(i.getDueDate());x.setInvoiceInstallmentNoSnapshot(i.getInstallmentNo());x.setInvoiceInstallmentCountSnapshot(i.getInstallmentCount());x.setInvoiceSubtotalSnapshot(n(i.getSubTotal()));x.setInvoiceDiscountSnapshot(n(i.getDiscount()));x.setInvoiceAmountSnapshot(n(i.getAmount()));x.setInvoiceVatSnapshot(n(i.getVat()));x.setInvoiceGrandTotalSnapshot(n(i.getGrandTotal()));x.setInvoicePaidTotalSnapshot(n(i.getPaidTotal()));x.setInvoiceOutstandingTotalSnapshot(n(i.getOutstandingTotal()));b.addInvoice(x);} }
    private void applyProfile(BillingEntity b,CustomerBillingProfileEntity p,CustomerEntity c){ if(p!=null){b.setBillingNameSnapshot(p.getBillingName());b.setCustomerTaxIdSnapshot(p.getTaxId());b.setCustomerBranchCodeSnapshot(p.getBranchCode());b.setCustomerBranchNameSnapshot(p.getBranchName());b.setBillingAddressSnapshot(String.join(" ",Arrays.asList(p.getAddressLine1(),p.getAddressLine2(),p.getSubdistrict(),p.getDistrict(),p.getProvince(),p.getPostcode())).trim());b.setCustomerContactSnapshot(p.getEmail());b.setCustomerPhoneSnapshot(p.getPhone());}else{b.setBillingNameSnapshot(c.getCompanyName()!=null?c.getCompanyName():c.getCustomerName());b.setCustomerTaxIdSnapshot(c.getTaxId());b.setCustomerBranchCodeSnapshot(c.getBranchNumber());b.setCustomerBranchNameSnapshot(c.getBranchName());b.setCustomerContactSnapshot(c.getEmail());} b.setCustomerNameSnapshot(c.getCustomerName()); b.setBillingCondition(c.getCustomerBillingCondition()); }
    private void calculate(BillingEntity b){BigDecimal s=BigDecimal.ZERO,invoiceDiscount=BigDecimal.ZERO,v=BigDecimal.ZERO,p=BigDecimal.ZERO,o=BigDecimal.ZERO;for(BillingInvoiceEntity x:b.getInvoices()){InvoiceEntity i=x.getInvoice();s=s.add(n(i.getSubTotal()));invoiceDiscount=invoiceDiscount.add(n(i.getDiscount()));v=v.add(n(i.getVat()));p=p.add(n(i.getPaidTotal()));o=o.add(n(i.getOutstandingTotal()));}BigDecimal d=b.getDiscount()==null?invoiceDiscount:n(b.getDiscount()).max(BigDecimal.ZERO);BigDecimal a=s.subtract(d).max(BigDecimal.ZERO);b.setSubtotal(s);b.setDiscount(d);b.setAmount(a);b.setVat(v);b.setGrandTotal(a.add(v));b.setPaidTotal(p);b.setOutstandingTotal(o);if(!b.getInvoices().isEmpty()){b.setVatRate(b.getInvoices().iterator().next().getInvoice().getVatRate());}}
    private BigDecimal n(BigDecimal v){return v==null?BigDecimal.ZERO:v;}
    private Specification<BillingEntity> spec(com.nutalig.controller.billing.request.SearchBillingRequest r){if(r==null)r=new com.nutalig.controller.billing.request.SearchBillingRequest(); final var q=r; return Specification.<BillingEntity>where(q.getBillingNo()==null?null:(root,c,b)->b.equal(root.get("billingNo"),q.getBillingNo())).and(q.getCustomerId()==null?null:(root,c,b)->b.equal(root.get("customer").get("id"),q.getCustomerId())).and(q.getStatus()==null?null:(root,c,b)->b.equal(root.get("status"),q.getStatus())).and(q.getDocDateStart()==null?null:(root,c,b)->b.greaterThanOrEqualTo(root.get("docDate"),q.getDocDateStart())).and(q.getDocDateEnd()==null?null:(root,c,b)->b.lessThanOrEqualTo(root.get("docDate"),q.getDocDateEnd())).and(q.getDueDateStart()==null?null:(root,c,b)->b.greaterThanOrEqualTo(root.get("dueDate"),q.getDueDateStart())).and(q.getDueDateEnd()==null?null:(root,c,b)->b.lessThanOrEqualTo(root.get("dueDate"),q.getDueDateEnd()));}
    private BillingDto map(BillingEntity b){BillingDto d=new BillingDto();d.setBillingNo(b.getBillingNo());d.setCustomerId(b.getCustomer()==null?null:b.getCustomer().getId());d.setCustomer(customerMapper.toDto(b.getCustomer()));d.setBillingProfileId(b.getBillingProfile()==null?null:String.valueOf(b.getBillingProfile().getId()));d.setDocDate(b.getDocDate()==null?null:b.getDocDate().toString());d.setDueDate(b.getDueDate()==null?null:b.getDueDate().toString());d.setStatus(b.getStatus().name());d.setCurrency(b.getCurrency()==null?null:b.getCurrency().name());d.setRemark(b.getRemark());d.setCancelReason(b.getCancelReason());d.setCustomerNameSnapshot(b.getCustomerNameSnapshot());d.setCustomerTaxIdSnapshot(b.getCustomerTaxIdSnapshot());d.setBillingNameSnapshot(b.getBillingNameSnapshot());d.setBillingAddressSnapshot(b.getBillingAddressSnapshot());d.setSubtotal(b.getSubtotal());d.setDiscount(b.getDiscount());d.setAmount(b.getAmount());d.setVatRate(b.getVatRate());d.setVat(b.getVat());d.setGrandTotal(b.getGrandTotal());d.setPaidTotal(b.getInvoices().stream().map(x->n(x.getInvoice().getPaidTotal())).reduce(BigDecimal.ZERO,BigDecimal::add));d.setOutstandingTotal(b.getInvoices().stream().map(x->n(x.getInvoice().getOutstandingTotal())).reduce(BigDecimal.ZERO,BigDecimal::add));List<BillingInvoiceDto> list=new ArrayList<>();for(BillingInvoiceEntity x:b.getInvoices()){InvoiceEntity i=x.getInvoice();BillingInvoiceDto z=new BillingInvoiceDto();z.setInvoiceNo(i.getInvoiceNo());z.setInvoiceDocDate(i.getDocDate()==null?null:i.getDocDate().toString());z.setInvoiceDueDate(i.getDueDate()==null?null:i.getDueDate().toString());z.setInstallmentNo(i.getInstallmentNo());z.setInstallmentCount(i.getInstallmentCount());z.setSubtotal(n(i.getSubTotal()));z.setDiscount(n(i.getDiscount()));z.setAmount(n(i.getAmount()));z.setVat(n(i.getVat()));z.setGrandTotal(n(i.getGrandTotal()));z.setPaidTotal(n(i.getPaidTotal()));z.setOutstandingTotal(n(i.getOutstandingTotal()));list.add(z);}d.setInvoices(list);return d;}
}
