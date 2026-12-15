package com.nutalig.repository;

import com.nutalig.entity.TransportQuoteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TransportQuoteRepository extends JpaRepository<TransportQuoteEntity, Long> {
    List<TransportQuoteEntity> findByDelivery_IdOrderByCreatedDateDesc(Long deliveryId);
    List<TransportQuoteEntity> findByQuoteRequest_IdOrderByQuotedAmountAsc(Long quoteRequestId);
}
