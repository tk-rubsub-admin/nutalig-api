package com.nutalig.repository;
import com.nutalig.entity.BillingInvoiceEntity; import org.springframework.data.jpa.repository.*; import org.springframework.data.repository.query.Param;
public interface BillingInvoiceRepository extends JpaRepository<BillingInvoiceEntity,Long> { @Query("select count(bi)>0 from BillingInvoiceEntity bi where bi.invoice.invoiceNo=:invoiceNo and bi.billing.status <> com.nutalig.constant.BillingStatus.CANCELLED") boolean existsActiveByInvoiceNo(@Param("invoiceNo") String invoiceNo); }
