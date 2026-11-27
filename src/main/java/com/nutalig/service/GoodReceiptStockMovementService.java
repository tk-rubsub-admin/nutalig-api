package com.nutalig.service;

import com.nutalig.constant.GoodReceiptStockMovementType;
import com.nutalig.entity.GoodReceiptDetailEntity;
import com.nutalig.entity.GoodReceiptEntity;
import com.nutalig.entity.GoodReceiptStockMovementEntity;
import com.nutalig.repository.GoodReceiptStockMovementRepository;
import com.nutalig.utils.DateUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

@Service
@RequiredArgsConstructor
public class GoodReceiptStockMovementService {
    private final GoodReceiptStockMovementRepository movementRepository;

    @Transactional
    public void recordReceipt(GoodReceiptEntity receipt, String userId) {
        for (GoodReceiptDetailEntity detail : receipt.getDetails()) {
            BigDecimal received = valueOrZero(detail.getReceivedQuantity());
            if (received.signum() <= 0) continue;
            GoodReceiptStockMovementEntity movement = newMovement(
                    receipt, detail, received, GoodReceiptStockMovementType.RECEIPT, userId);
            movementRepository.save(movement);
        }
    }

    @Transactional
    public void reverseReceipt(GoodReceiptEntity receipt, String userId) {
        movementRepository.findByReceipt_ReceiptNoAndMovementType(
                        receipt.getReceiptNo(), GoodReceiptStockMovementType.RECEIPT)
                .stream()
                .filter(movement -> !movementRepository.existsByReverseOf_Id(movement.getId()))
                .forEach(movement -> {
                    GoodReceiptStockMovementEntity reverse = new GoodReceiptStockMovementEntity();
                    reverse.setReceipt(receipt);
                    reverse.setReceiptDetail(movement.getReceiptDetail());
                    reverse.setDeliveryDetailId(movement.getDeliveryDetailId());
                    reverse.setWarehouseId(movement.getWarehouseId());
                    reverse.setWarehouseLocationId(movement.getWarehouseLocationId());
                    reverse.setPurchaseOrderDetailId(movement.getPurchaseOrderDetailId());
                    reverse.setPurchaseOrderDetailComponentId(movement.getPurchaseOrderDetailComponentId());
                    reverse.setItemName(movement.getItemName());
                    reverse.setMovementType(GoodReceiptStockMovementType.REVERSE_RECEIPT);
                    reverse.setQuantity(movement.getQuantity().negate());
                    reverse.setMovementAt(ZonedDateTime.now(DateUtil.getTimeZone()));
                    reverse.setCreatedBy(userId);
                    reverse.setReverseOf(movement);
                    movementRepository.save(reverse);
                });
    }

    private GoodReceiptStockMovementEntity newMovement(
            GoodReceiptEntity receipt,
            GoodReceiptDetailEntity detail,
            BigDecimal quantity,
            GoodReceiptStockMovementType type,
            String userId
    ) {
        var deliveryDetail = detail.getDeliveryDetail();
        var movement = new GoodReceiptStockMovementEntity();
        movement.setReceipt(receipt);
        movement.setReceiptDetail(detail);
        movement.setDeliveryDetailId(deliveryDetail.getId());
        movement.setWarehouseId(receipt.getWarehouseId());
        movement.setWarehouseLocationId(detail.getWarehouseLocationId());
        movement.setPurchaseOrderDetailId(deliveryDetail.getPurchaseOrderDetail().getId());
        movement.setPurchaseOrderDetailComponentId(deliveryDetail.getPurchaseOrderDetailComponent() == null
                ? null : deliveryDetail.getPurchaseOrderDetailComponent().getId());
        movement.setItemName(detail.getDeliveryDetail().getProductNameSnapshot());
        movement.setMovementType(type);
        movement.setQuantity(quantity);
        movement.setMovementAt(ZonedDateTime.now(DateUtil.getTimeZone()));
        movement.setCreatedBy(userId);
        return movement;
    }

    private BigDecimal valueOrZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
