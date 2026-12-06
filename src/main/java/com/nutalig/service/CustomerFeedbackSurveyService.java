package com.nutalig.service;

import com.nutalig.constant.CustomerFeedbackSurveyChannel;
import com.nutalig.constant.CustomerFeedbackSurveyStatus;
import com.nutalig.constant.SalesOrderStatus;
import com.nutalig.dto.CustomerFeedbackDashboardDto;
import com.nutalig.dto.CustomerFeedbackSurveyDto;
import com.nutalig.entity.CustomerFeedbackResponseEntity;
import com.nutalig.entity.CustomerFeedbackSurveyEntity;
import com.nutalig.entity.CustomerEntity;
import com.nutalig.entity.SalesOrderEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.CustomerFeedbackResponseRepository;
import com.nutalig.repository.CustomerFeedbackSurveyRepository;
import com.nutalig.repository.SalesOrderRepository;
import com.nutalig.repository.CustomerRepository;
import com.nutalig.controller.customerfeedback.request.SubmitCustomerFeedbackRequest;
import com.nutalig.utils.DateUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Base64;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CustomerFeedbackSurveyService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int EXPIRY_DAYS = 90;

    private final CustomerFeedbackSurveyRepository surveyRepository;
    private final CustomerFeedbackResponseRepository responseRepository;
    private final SalesOrderRepository salesOrderRepository;
    private final CustomerRepository customerRepository;
    private final CustomerFeedbackNotificationService notificationService;

    @Transactional
    public CustomerFeedbackSurveyEntity ensureForCompletedSalesOrder(String salesOrderNo) {
        if (StringUtils.isBlank(salesOrderNo)) return null;

        SalesOrderEntity salesOrder = salesOrderRepository.findById(salesOrderNo).orElse(null);
        if (salesOrder == null || salesOrder.getStatus() != SalesOrderStatus.COMPLETED) return null;
        if (surveyRepository.findBySalesOrderNo(salesOrderNo).isPresent()) return null;

        CustomerFeedbackSurveyEntity survey = new CustomerFeedbackSurveyEntity();
        String rawToken = generateToken();
        survey.setSurveyTokenHash(hash(rawToken));
        survey.setSalesOrderNo(salesOrderNo);
        CustomerEntity customer = salesOrder.getCustomer();
        survey.setCustomerId(customer == null ? null : customer.getId());
        survey.setStatus(CustomerFeedbackSurveyStatus.CREATED);
        survey.setExpiresAt(ZonedDateTime.now(DateUtil.getTimeZone()).plusDays(EXPIRY_DAYS));

        if (customer != null && StringUtils.isNotBlank(customer.getEmail())) {
            survey.setChannel(CustomerFeedbackSurveyChannel.EMAIL);
            survey.setRecipientSnapshot(customer.getEmail().trim());
            log.info("Customer feedback survey created for {}; email delivery is pending configuration", salesOrderNo);
        } else {
            log.warn("Customer feedback survey created without recipient for sales order {}", salesOrderNo);
        }

        CustomerFeedbackSurveyEntity saved = surveyRepository.save(survey);
        if (notificationService.sendEmail(saved, rawToken)) {
            saved.setStatus(CustomerFeedbackSurveyStatus.SENT);
            saved.setSentAt(ZonedDateTime.now(DateUtil.getTimeZone()));
            saved = surveyRepository.save(saved);
        }
        log.info("Customer feedback survey {} created for sales order {}", saved.getId(), salesOrderNo);
        return saved;
    }

    @Transactional
    public CustomerFeedbackSurveyDto resend(String salesOrderNo) throws DataNotFoundException, InvalidRequestException {
        SalesOrderEntity salesOrder = salesOrderRepository.findById(salesOrderNo)
                .orElseThrow(() -> new DataNotFoundException("Sales order " + salesOrderNo + " not found"));
        if (salesOrder.getStatus() != SalesOrderStatus.COMPLETED) {
            throw new InvalidRequestException("Feedback survey can only be sent for a completed sales order");
        }

        CustomerFeedbackSurveyEntity survey = surveyRepository.findBySalesOrderNo(salesOrderNo).orElse(null);
        if (survey == null) {
            ensureForCompletedSalesOrder(salesOrderNo);
            survey = surveyRepository.findBySalesOrderNo(salesOrderNo)
                    .orElseThrow(() -> new InvalidRequestException("Cannot create feedback survey"));
        }
        if (survey.getStatus() == CustomerFeedbackSurveyStatus.RESPONDED) {
            throw new InvalidRequestException("This feedback survey has already been submitted");
        }

        String rawToken = generateToken();
        survey.setSurveyTokenHash(hash(rawToken));
        survey.setExpiresAt(ZonedDateTime.now(DateUtil.getTimeZone()).plusDays(EXPIRY_DAYS));
        survey.setStatus(CustomerFeedbackSurveyStatus.CREATED);
        survey.setOpenedAt(null);
        survey.setSentAt(null);
        if (salesOrder.getCustomer() != null && StringUtils.isNotBlank(salesOrder.getCustomer().getEmail())) {
            survey.setChannel(CustomerFeedbackSurveyChannel.EMAIL);
            survey.setRecipientSnapshot(salesOrder.getCustomer().getEmail().trim());
        }
        survey = surveyRepository.save(survey);
        if (notificationService.sendEmail(survey, rawToken)) {
            survey.setStatus(CustomerFeedbackSurveyStatus.SENT);
            survey.setSentAt(ZonedDateTime.now(DateUtil.getTimeZone()));
            survey = surveyRepository.save(survey);
        }
        return toDto(survey, responseRepository.findBySurveyId(survey.getId()).orElse(null));
    }

    @Transactional
    public CustomerFeedbackSurveyDto resolvePublic(String token) throws DataNotFoundException, InvalidRequestException {
        CustomerFeedbackSurveyEntity survey = findByToken(token);
        expireIfNeeded(survey);
        if (survey.getStatus() == CustomerFeedbackSurveyStatus.EXPIRED) {
            throw new InvalidRequestException("This feedback survey has expired");
        }
        if (survey.getStatus() == CustomerFeedbackSurveyStatus.RESPONDED) {
            throw new InvalidRequestException("This feedback survey has already been submitted");
        }
        if (survey.getOpenedAt() == null) {
            survey.setOpenedAt(ZonedDateTime.now(DateUtil.getTimeZone()));
            survey.setStatus(CustomerFeedbackSurveyStatus.OPENED);
            surveyRepository.save(survey);
        }
        return toDto(survey, null);
    }

    @Transactional
    public CustomerFeedbackSurveyDto submitPublic(
            String token,
            SubmitCustomerFeedbackRequest request,
            HttpServletRequest httpRequest
    ) throws DataNotFoundException, InvalidRequestException {
        CustomerFeedbackSurveyEntity survey = findByToken(token);
        expireIfNeeded(survey);
        if (survey.getStatus() == CustomerFeedbackSurveyStatus.EXPIRED) {
            throw new InvalidRequestException("This feedback survey has expired");
        }
        if (survey.getStatus() == CustomerFeedbackSurveyStatus.RESPONDED
                || responseRepository.findBySurveyId(survey.getId()).isPresent()) {
            throw new InvalidRequestException("This feedback survey has already been submitted");
        }
        if (request == null || request.getRating() == null || request.getRating() < 1 || request.getRating() > 5) {
            throw new InvalidRequestException("Rating must be between 1 and 5");
        }

        CustomerFeedbackResponseEntity response = new CustomerFeedbackResponseEntity();
        response.setSurvey(survey);
        response.setRating(request.getRating());
        response.setComment(StringUtils.trimToNull(request.getComment()));
        response.setSubmittedAt(ZonedDateTime.now(DateUtil.getTimeZone()));
        response.setSubmittedIpHash(hash(httpRequest == null ? null : httpRequest.getRemoteAddr()));
        response.setUserAgent(httpRequest == null ? null : StringUtils.left(httpRequest.getHeader("User-Agent"), 500));
        responseRepository.save(response);

        survey.setStatus(CustomerFeedbackSurveyStatus.RESPONDED);
        survey.setRespondedAt(response.getSubmittedAt());
        surveyRepository.save(survey);
        return toDto(survey, response);
    }

    @Transactional(readOnly = true)
    public CustomerFeedbackDashboardDto dashboard(LocalDate startDate, LocalDate endDate) {
        LocalDate start = startDate == null ? LocalDate.now(DateUtil.getTimeZone()).minusDays(29) : startDate;
        LocalDate end = endDate == null ? LocalDate.now(DateUtil.getTimeZone()) : endDate;
        ZonedDateTime startAt = start.atStartOfDay(DateUtil.getTimeZone());
        ZonedDateTime endAt = end.plusDays(1).atStartOfDay(DateUtil.getTimeZone());

        List<CustomerFeedbackSurveyEntity> surveys = surveyRepository.findAll().stream()
                .filter(s -> s.getCreatedDate() != null && !s.getCreatedDate().isBefore(startAt) && s.getCreatedDate().isBefore(endAt))
                .toList();
        List<CustomerFeedbackResponseEntity> responses = surveys.stream()
                .map(s -> responseRepository.findBySurveyId(s.getId()).orElse(null))
                .filter(r -> r != null)
                .toList();

        CustomerFeedbackDashboardDto dto = new CustomerFeedbackDashboardDto();
        dto.setStartDate(start);
        dto.setEndDate(end);
        dto.setTotalSurveys(surveys.size());
        dto.setRespondedSurveys(responses.size());
        dto.setPendingSurveys(surveys.stream().filter(s -> s.getStatus() != CustomerFeedbackSurveyStatus.RESPONDED && s.getStatus() != CustomerFeedbackSurveyStatus.EXPIRED).count());
        dto.setExpiredSurveys(surveys.stream().filter(s -> s.getStatus() == CustomerFeedbackSurveyStatus.EXPIRED).count());
        BigDecimal totalRating = responses.stream().map(r -> BigDecimal.valueOf(r.getRating())).reduce(BigDecimal.ZERO, BigDecimal::add);
        dto.setAverageRating(responses.isEmpty() ? BigDecimal.ZERO : totalRating.divide(BigDecimal.valueOf(responses.size()), 2, RoundingMode.HALF_UP));
        dto.setResponseRate(surveys.isEmpty() ? BigDecimal.ZERO : BigDecimal.valueOf(responses.size() * 100.0 / surveys.size()).setScale(2, RoundingMode.HALF_UP));
        return dto;
    }

    @Transactional(readOnly = true)
    public List<CustomerFeedbackSurveyDto> list(LocalDate startDate, LocalDate endDate) {
        LocalDate start = startDate == null ? LocalDate.now(DateUtil.getTimeZone()).minusDays(29) : startDate;
        LocalDate end = endDate == null ? LocalDate.now(DateUtil.getTimeZone()) : endDate;
        ZonedDateTime startAt = start.atStartOfDay(DateUtil.getTimeZone());
        ZonedDateTime endAt = end.plusDays(1).atStartOfDay(DateUtil.getTimeZone());
        return surveyRepository.findAll().stream()
                .filter(s -> s.getCreatedDate() != null && !s.getCreatedDate().isBefore(startAt) && s.getCreatedDate().isBefore(endAt))
                .map(s -> toDto(s, responseRepository.findBySurveyId(s.getId()).orElse(null)))
                .toList();
    }

    private CustomerFeedbackSurveyEntity findByToken(String token) throws DataNotFoundException {
        if (StringUtils.isBlank(token)) throw new DataNotFoundException("Feedback survey not found");
        return surveyRepository.findBySurveyTokenHash(hash(token.trim()))
                .orElseThrow(() -> new DataNotFoundException("Feedback survey not found"));
    }

    private void expireIfNeeded(CustomerFeedbackSurveyEntity survey) {
        if (survey.getExpiresAt() != null
                && survey.getExpiresAt().isBefore(ZonedDateTime.now(DateUtil.getTimeZone()))
                && survey.getStatus() != CustomerFeedbackSurveyStatus.RESPONDED) {
            survey.setStatus(CustomerFeedbackSurveyStatus.EXPIRED);
            surveyRepository.save(survey);
        }
    }

    private CustomerFeedbackSurveyDto toDto(CustomerFeedbackSurveyEntity survey, CustomerFeedbackResponseEntity response) {
        CustomerFeedbackSurveyDto dto = new CustomerFeedbackSurveyDto();
        dto.setId(survey.getId());
        dto.setSalesOrderNo(survey.getSalesOrderNo());
        dto.setCustomerId(survey.getCustomerId());
        if (survey.getCustomerId() != null) {
            customerRepository.findById(survey.getCustomerId()).ifPresent(c -> dto.setCustomerName(StringUtils.defaultIfBlank(c.getCompanyName(), c.getCustomerName())));
        }
        dto.setStatus(survey.getStatus());
        dto.setChannel(survey.getChannel());
        dto.setRecipientSnapshot(survey.getRecipientSnapshot());
        dto.setExpiresAt(survey.getExpiresAt());
        dto.setSentAt(survey.getSentAt());
        dto.setOpenedAt(survey.getOpenedAt());
        dto.setRespondedAt(survey.getRespondedAt());
        if (response != null) {
            dto.setRating(response.getRating());
            dto.setComment(response.getComment());
        }
        return dto;
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] result = digest.digest(StringUtils.defaultString(value).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : result) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
