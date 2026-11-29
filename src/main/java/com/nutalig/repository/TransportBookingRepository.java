package com.nutalig.repository;

import com.nutalig.entity.TransportBookingEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TransportBookingRepository extends JpaRepository<TransportBookingEntity, Long> {
    List<TransportBookingEntity> findByDelivery_IdOrderByCreatedDateDesc(Long deliveryId);
    Optional<TransportBookingEntity> findByIdempotencyKey(String idempotencyKey);
}
