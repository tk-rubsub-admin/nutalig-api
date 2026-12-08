package com.nutalig.repository;
import com.nutalig.entity.BillingEntity; import org.springframework.data.jpa.repository.*; import org.springframework.data.repository.query.Param;
import java.util.*;
public interface BillingRepository extends JpaRepository<BillingEntity,String>, JpaSpecificationExecutor<BillingEntity> {
 @Query("select b from BillingEntity b join b.invoices bi where bi.invoice.invoiceNo=:invoiceNo and b.status <> com.nutalig.constant.BillingStatus.CANCELLED") List<BillingEntity> findActiveByInvoiceNo(@Param("invoiceNo") String invoiceNo);
}
