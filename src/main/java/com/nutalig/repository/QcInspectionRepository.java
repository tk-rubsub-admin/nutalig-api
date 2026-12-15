package com.nutalig.repository;
import com.nutalig.entity.QcInspectionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.math.BigDecimal;
import java.time.LocalDate;
public interface QcInspectionRepository extends JpaRepository<QcInspectionEntity, Long> {
    List<QcInspectionEntity> findByDelivery_IdOrderByInspectionDateDescIdDesc(Long deliveryId);
    @Query("""
            select i from QcInspectionEntity i
            where (:inspectionNo is null or lower(i.inspectionNo) like lower(concat('%', :inspectionNo, '%')))
              and (:receiptNo is null or lower(i.receipt.receiptNo) like lower(concat('%', :receiptNo, '%')))
              and (:status is null or i.status = :status)
              and (:inspectionDateStart is null or i.inspectionDate >= :inspectionDateStart)
              and (:inspectionDateEnd is null or i.inspectionDate <= :inspectionDateEnd)
            """)
    Page<QcInspectionEntity> search(@Param("inspectionNo") String inspectionNo,
                                    @Param("receiptNo") String receiptNo,
                                    @Param("status") com.nutalig.constant.QcInspectionStatus status,
                                    @Param("inspectionDateStart") LocalDate inspectionDateStart,
                                    @Param("inspectionDateEnd") LocalDate inspectionDateEnd,
                                    Pageable pageable);
    @Query("""
            select coalesce(sum(item.inspectedQuantity), 0)
            from QcInspectionItemEntity item
            where item.goodReceiptDetail.id = :goodReceiptDetailId
              and item.inspection.status <> com.nutalig.constant.QcInspectionStatus.CANCELLED
              and (:excludeInspectionId is null or item.inspection.id <> :excludeInspectionId)
            """)
    BigDecimal sumActiveInspectedQuantity(@Param("goodReceiptDetailId") Long goodReceiptDetailId,
                                          @Param("excludeInspectionId") Long excludeInspectionId);
    @Query("select i from QcInspectionEntity i join fetch i.items item where item.id = :itemId")
    List<QcInspectionEntity> findByItemId(@Param("itemId") Long itemId);
}
