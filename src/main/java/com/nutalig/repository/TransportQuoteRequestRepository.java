package com.nutalig.repository;

import com.nutalig.entity.TransportQuoteRequestEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TransportQuoteRequestRepository extends JpaRepository<TransportQuoteRequestEntity, Long> {
    Optional<TransportQuoteRequestEntity> findByRequestNo(String requestNo);
}
