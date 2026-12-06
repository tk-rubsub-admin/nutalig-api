package com.nutalig.entity;

import com.nutalig.constant.CustomerFeedbackSurveyChannel;
import com.nutalig.constant.CustomerFeedbackSurveyStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.ZonedDateTime;

@Getter
@Setter
@Entity
@Table(name = "customer_feedback_survey")
public class CustomerFeedbackSurveyEntity extends AuditDateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "survey_token_hash", nullable = false, unique = true, length = 64)
    private String surveyTokenHash;

    @Column(name = "sales_order_no", nullable = false, unique = true, length = 50)
    private String salesOrderNo;

    @Column(name = "customer_id", length = 255)
    private String customerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CustomerFeedbackSurveyStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", length = 20)
    private CustomerFeedbackSurveyChannel channel;

    @Column(name = "recipient_snapshot", length = 255)
    private String recipientSnapshot;

    @Column(name = "expires_at", nullable = false)
    private ZonedDateTime expiresAt;

    @Column(name = "sent_at")
    private ZonedDateTime sentAt;

    @Column(name = "opened_at")
    private ZonedDateTime openedAt;

    @Column(name = "responded_at")
    private ZonedDateTime respondedAt;
}
