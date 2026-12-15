package com.nutalig.repository;

import com.nutalig.entity.GoodReceiptEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import com.nutalig.constant.GoodReceiptStatus;

public interface GoodReceiptRepository extends JpaRepository<GoodReceiptEntity, String> {
    @Query("""
            select receipt from GoodReceiptEntity receipt
            left join receipt.delivery delivery
            where (:receiptNo is null or lower(receipt.receiptNo) like lower(concat('%', :receiptNo, '%')))
              and (:purchaseOrderNo is null or lower(receipt.purchaseOrder.purchaseOrderNo) like lower(concat('%', :purchaseOrderNo, '%')))
              and (:status is null or receipt.status = :status)
              and (:receivedDateStart is null or receipt.receivedDate >= :receivedDateStart)
              and (:receivedDateEnd is null or receipt.receivedDate <= :receivedDateEnd)
            """)
    Page<GoodReceiptEntity> search(
            @Param("receiptNo") String receiptNo,
            @Param("purchaseOrderNo") String purchaseOrderNo,
            @Param("status") GoodReceiptStatus status,
            @Param("receivedDateStart") java.time.LocalDate receivedDateStart,
            @Param("receivedDateEnd") java.time.LocalDate receivedDateEnd,
            Pageable pageable
    );
    List<GoodReceiptEntity> findByDelivery_IdOrderByCreatedDateDesc(Long deliveryId);

    List<GoodReceiptEntity> findByPurchaseOrder_PurchaseOrderNoOrderByCreatedDateDesc(String purchaseOrderNo);

    Optional<GoodReceiptEntity> findByReceiptNoAndPurchaseOrder_PurchaseOrderNo(
            String receiptNo, String purchaseOrderNo);

    List<GoodReceiptEntity> findByScheduledQcDateIsNotNullAndStatusOrderByScheduledQcDateAscCreatedDateAsc(
            GoodReceiptStatus status);
}
