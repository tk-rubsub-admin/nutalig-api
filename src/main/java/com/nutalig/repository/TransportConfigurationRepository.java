package com.nutalig.repository;

import com.nutalig.constant.TransportProvider;
import com.nutalig.entity.TransportConfigurationEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TransportConfigurationRepository extends JpaRepository<TransportConfigurationEntity, Long> {
    List<TransportConfigurationEntity> findAllByOrderByProviderAscAccountCodeAsc();
    Optional<TransportConfigurationEntity> findByProviderAndAccountCode(
            TransportProvider provider, String accountCode);
    List<TransportConfigurationEntity> findByEnabledTrueAndLastTestStatusOrderByProviderAscAccountCodeAsc(String lastTestStatus);
}
