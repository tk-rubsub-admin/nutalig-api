package com.nutalig.service;

import com.nutalig.constant.GoodReceiptStockMovementType;
import com.nutalig.entity.PurchaseOrderDeliveryDetailEntity;
import com.nutalig.entity.PurchaseOrderDetailEntity;
import com.nutalig.entity.GoodReceiptDetailEntity;
import com.nutalig.entity.GoodReceiptEntity;
import com.nutalig.entity.GoodReceiptStockMovementEntity;
import com.nutalig.repository.GoodReceiptStockMovementRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GoodReceiptStockMovementServiceTest {
    @Mock
    private GoodReceiptStockMovementRepository movementRepository;

    @InjectMocks
    private GoodReceiptStockMovementService service;

    @Test
    void recordsOnlyAcceptedQuantityAsReceiptMovement() {
        GoodReceiptEntity receipt = receiptWithDetail(new BigDecimal("7"));

        service.recordReceipt(receipt, "USER-1");

        ArgumentCaptor<GoodReceiptStockMovementEntity> captor =
                ArgumentCaptor.forClass(GoodReceiptStockMovementEntity.class);
        verify(movementRepository).save(captor.capture());
        GoodReceiptStockMovementEntity movement = captor.getValue();
        assertThat(movement.getMovementType()).isEqualTo(GoodReceiptStockMovementType.RECEIPT);
        assertThat(movement.getQuantity()).isEqualByComparingTo("7");
        assertThat(movement.getCreatedBy()).isEqualTo("USER-1");
    }

    @Test
    void createsReverseMovementWhenReceiptIsCancelled() {
        GoodReceiptEntity receipt = receiptWithDetail(new BigDecimal("3"));
        GoodReceiptStockMovementEntity original = new GoodReceiptStockMovementEntity();
        original.setReceipt(receipt);
        original.setReceiptDetail(receipt.getDetails().get(0));
        original.setDeliveryDetailId(11L);
        original.setWarehouseId(2L);
        original.setPurchaseOrderDetailId(5L);
        original.setQuantity(new BigDecimal("3"));
        original.setMovementType(GoodReceiptStockMovementType.RECEIPT);
        original.setId(99L);
        when(movementRepository.findByReceipt_ReceiptNoAndMovementType(
                receipt.getReceiptNo(), GoodReceiptStockMovementType.RECEIPT))
                .thenReturn(List.of(original));
        when(movementRepository.existsByReverseOf_Id(99L)).thenReturn(false);

        service.reverseReceipt(receipt, "USER-1");

        ArgumentCaptor<GoodReceiptStockMovementEntity> captor =
                ArgumentCaptor.forClass(GoodReceiptStockMovementEntity.class);
        verify(movementRepository).save(captor.capture());
        assertThat(captor.getValue().getMovementType())
                .isEqualTo(GoodReceiptStockMovementType.REVERSE_RECEIPT);
        assertThat(captor.getValue().getQuantity()).isEqualByComparingTo("-3");
        assertThat(captor.getValue().getReverseOf()).isSameAs(original);
    }

    private GoodReceiptEntity receiptWithDetail(BigDecimal quantity) {
        GoodReceiptEntity receipt = new GoodReceiptEntity();
        receipt.setReceiptNo("NTL-GR2026110001");
        receipt.setWarehouseId(2L);
        PurchaseOrderDeliveryDetailEntity deliveryDetail = new PurchaseOrderDeliveryDetailEntity();
        deliveryDetail.setId(11L);
        deliveryDetail.setProductNameSnapshot("Test item");
        PurchaseOrderDetailEntity purchaseOrderDetail = new PurchaseOrderDetailEntity();
        purchaseOrderDetail.setId(5L);
        deliveryDetail.setPurchaseOrderDetail(purchaseOrderDetail);
        GoodReceiptDetailEntity detail = new GoodReceiptDetailEntity();
        detail.setReceipt(receipt);
        detail.setDeliveryDetail(deliveryDetail);
        detail.setReceivedQuantity(quantity);
        detail.setWarehouseLocationId(3L);
        receipt.addDetail(detail);
        return receipt;
    }
}
