package com.nutalig.repository;

import com.nutalig.constant.CustomerFeedbackSurveyStatus;
import com.nutalig.entity.CustomerFeedbackSurveyEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CustomerFeedbackSurveyRepository extends JpaRepository<CustomerFeedbackSurveyEntity, Long> {
    Optional<CustomerFeedbackSurveyEntity> findBySurveyTokenHash(String surveyTokenHash);

    Optional<CustomerFeedbackSurveyEntity> findBySalesOrderNo(String salesOrderNo);

    @Query("""
        select s from CustomerFeedbackSurveyEntity s
        where s.createdDate >= :startAt and s.createdDate < :endAt
        order by s.createdDate desc
        """)
    List<CustomerFeedbackSurveyEntity> findCreatedBetween(
            @Param("startAt") LocalDateTime startAt,
            @Param("endAt") LocalDateTime endAt
    );

    long countByStatus(CustomerFeedbackSurveyStatus status);
}
