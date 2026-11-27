package com.nutalig.repository;

import com.nutalig.entity.GoodReceiptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GoodReceiptRepository extends JpaRepository<GoodReceiptEntity, String> {
    List<GoodReceiptEntity> findByDelivery_IdOrderByCreatedDateDesc(Long deliveryId);

    List<GoodReceiptEntity> findByPurchaseOrder_PurchaseOrderNoOrderByCreatedDateDesc(String purchaseOrderNo);

    Optional<GoodReceiptEntity> findByReceiptNoAndPurchaseOrder_PurchaseOrderNo(
            String receiptNo, String purchaseOrderNo);
}
