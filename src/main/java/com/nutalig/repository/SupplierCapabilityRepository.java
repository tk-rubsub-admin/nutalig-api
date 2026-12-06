package com.nutalig.repository;

import com.nutalig.constant.Status;
import com.nutalig.entity.SupplierCapabilityEntity;
import com.nutalig.entity.SupplierEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SupplierCapabilityRepository extends JpaRepository<SupplierCapabilityEntity, String> {

    List<SupplierCapabilityEntity> findAllBySupplier_IdAndStatusOrderByProductFamilyCodeAscProductMaterialCodeAsc(
            String supplierId,
            Status status
    );

    @Query("""
            select capability
            from SupplierCapability capability
            where capability.productFamilyCode = :productFamilyCode
              and capability.status = :capabilityStatus
              and capability.supplier.status = :supplierStatus
            """)
    List<SupplierCapabilityEntity> findActiveByProductFamily(
            @Param("productFamilyCode") String productFamilyCode,
            @Param("capabilityStatus") Status capabilityStatus,
            @Param("supplierStatus") Status supplierStatus
    );

    boolean existsBySupplier_IdAndProductFamilyCodeAndProductMaterialCodeIsNullAndStatus(
            String supplierId,
            String productFamilyCode,
            Status status
    );

    boolean existsBySupplier_IdAndProductFamilyCodeAndProductMaterialCodeAndStatus(
            String supplierId,
            String productFamilyCode,
            String productMaterialCode,
            Status status
    );

    @Query("""
            select case when count(capability) > 0 then true else false end
            from SupplierCapability capability
            where capability.supplier.id = :supplierId
              and capability.productFamilyCode = :productFamilyCode
              and capability.status = :status
              and (:productSubtype1Code is null
                   or capability.productSubtype1Code is null
                   or capability.productSubtype1Code = :productSubtype1Code)
              and (:productMaterialCode is null
                   or capability.productMaterialCode is null
                   or capability.productMaterialCode = :productMaterialCode)
            """)
    boolean existsApplicableCapability(
            @Param("supplierId") String supplierId,
            @Param("productFamilyCode") String productFamilyCode,
            @Param("productSubtype1Code") String productSubtype1Code,
            @Param("productMaterialCode") String productMaterialCode,
            @Param("status") Status status
    );

    boolean existsBySupplier_IdAndProductFamilyCodeAndProductMaterialCodeIsNotNullAndStatus(
            String supplierId,
            String productFamilyCode,
            Status status
    );

    Optional<SupplierCapabilityEntity> findBySupplier_IdAndProductFamilyCodeAndProductMaterialCodeIsNullAndStatus(
            String supplierId,
            String productFamilyCode,
            Status status
    );

    Optional<SupplierCapabilityEntity> findBySupplier_IdAndProductFamilyCodeAndProductMaterialCodeAndStatus(
            String supplierId,
            String productFamilyCode,
            String productMaterialCode,
            Status status
    );

    @Query("""
            select distinct capability.supplier
            from SupplierCapability capability
            where capability.status = :capabilityStatus
              and capability.supplier.status = :supplierStatus
              and capability.productFamilyCode = :productFamilyCode
              and (
                    :productSubtype1Code is null
                    or capability.productSubtype1Code is null
                    or capability.productSubtype1Code = :productSubtype1Code
              )
              and (
                    :productMaterialCode is null
                    or capability.productMaterialCode is null
                    or capability.productMaterialCode = :productMaterialCode
              )
            """)
    List<SupplierEntity> findSuggestedSuppliers(
            @Param("productFamilyCode") String productFamilyCode,
            @Param("productSubtype1Code") String productSubtype1Code,
            @Param("productMaterialCode") String productMaterialCode,
            @Param("capabilityStatus") Status capabilityStatus,
            @Param("supplierStatus") Status supplierStatus
    );
}
