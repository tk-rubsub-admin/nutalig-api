package com.nutalig.repository;

import com.nutalig.entity.CustomerFeedbackResponseEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.Optional;

public interface CustomerFeedbackResponseRepository extends JpaRepository<CustomerFeedbackResponseEntity, Long> {
    Optional<CustomerFeedbackResponseEntity> findBySurveyId(Long surveyId);

    @Query("select coalesce(avg(r.rating), 0) from CustomerFeedbackResponseEntity r")
    BigDecimal averageRating();

    @Query("select count(r) from CustomerFeedbackResponseEntity r where r.rating <= :rating")
    long countRatingAtMost(int rating);
}
