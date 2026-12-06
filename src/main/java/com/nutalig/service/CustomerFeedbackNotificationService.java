package com.nutalig.service;

import com.nutalig.entity.CustomerFeedbackSurveyEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerFeedbackNotificationService {
    private final ObjectProvider<JavaMailSender> mailSenderProvider;

    @Value("${app.public-base-url:http://localhost:3000}")
    private String publicBaseUrl;

    @Value("${spring.mail.username:}")
    private String fromAddress;

    public boolean sendEmail(CustomerFeedbackSurveyEntity survey, String rawToken) {
        if (survey == null || StringUtils.isBlank(survey.getRecipientSnapshot()) || StringUtils.isBlank(rawToken)) {
            return false;
        }
        JavaMailSender mailSender = mailSenderProvider.getIfAvailable();
        if (mailSender == null) {
            log.warn("Customer feedback email is not configured for sales order {}", survey.getSalesOrderNo());
            return false;
        }
        try {
            String baseUrl = StringUtils.stripEnd(StringUtils.defaultString(publicBaseUrl), "/");
            SimpleMailMessage message = new SimpleMailMessage();
            if (StringUtils.isNotBlank(fromAddress)) message.setFrom(fromAddress);
            message.setTo(survey.getRecipientSnapshot());
            message.setSubject("ขอความคิดเห็นเกี่ยวกับการให้บริการ NUTALIG");
            message.setText("ขอขอบคุณที่ใช้บริการ NUTALIG\n\n"
                    + "กรุณาประเมินประสบการณ์ของคุณผ่านลิงก์นี้:\n"
                    + baseUrl + "/customer-feedback/" + rawToken + "\n\n"
                    + "ลิงก์นี้หมดอายุวันที่ "
                    + survey.getExpiresAt().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
            mailSender.send(message);
            log.info("Customer feedback survey email sent for sales order {}", survey.getSalesOrderNo());
            return true;
        } catch (Exception exception) {
            log.warn("Cannot send customer feedback survey email for sales order {}", survey.getSalesOrderNo(), exception);
            return false;
        }
    }
}
