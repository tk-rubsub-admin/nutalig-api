package com.nutalig.repository;

import com.nutalig.entity.ComponentDictionaryEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;

public interface ComponentDictionaryRepository extends JpaRepository<ComponentDictionaryEntity, Long>, JpaSpecificationExecutor<ComponentDictionaryEntity> {
    Optional<ComponentDictionaryEntity> findByComponentCodeIgnoreCase(String componentCode);
    boolean existsByComponentCodeIgnoreCase(String componentCode);
    boolean existsByComponentCodeIgnoreCaseAndIdNot(String componentCode, Long id);
}
