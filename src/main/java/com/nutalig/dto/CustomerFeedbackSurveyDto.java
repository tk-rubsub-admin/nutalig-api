package com.nutalig.dto;

import com.nutalig.constant.CustomerFeedbackSurveyChannel;
import com.nutalig.constant.CustomerFeedbackSurveyStatus;
import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class CustomerFeedbackSurveyDto {
    private Long id;
    private String salesOrderNo;
    private String customerId;
    private String customerName;
    private CustomerFeedbackSurveyStatus status;
    private CustomerFeedbackSurveyChannel channel;
    private String recipientSnapshot;
    private ZonedDateTime expiresAt;
    private ZonedDateTime sentAt;
    private ZonedDateTime openedAt;
    private ZonedDateTime respondedAt;
    private Integer rating;
    private String comment;
}
