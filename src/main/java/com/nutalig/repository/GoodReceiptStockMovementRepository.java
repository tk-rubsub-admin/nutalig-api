package com.nutalig.repository;

import com.nutalig.entity.GoodReceiptStockMovementEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GoodReceiptStockMovementRepository
        extends JpaRepository<GoodReceiptStockMovementEntity, Long> {
    List<GoodReceiptStockMovementEntity> findByReceipt_ReceiptNoAndMovementType(
            String receiptNo,
            com.nutalig.constant.GoodReceiptStockMovementType movementType
    );

    boolean existsByReverseOf_Id(Long movementId);
}
