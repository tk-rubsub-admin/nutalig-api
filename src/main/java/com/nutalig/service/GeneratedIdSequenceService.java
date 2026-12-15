package com.nutalig.service;

import com.nutalig.entity.GeneratedIdSequenceEntity;
import com.nutalig.repository.GeneratedIdSequenceRepository;
import com.nutalig.utils.DateUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

@Slf4j
@Service
@RequiredArgsConstructor
public class GeneratedIdSequenceService {

    private final GeneratedIdSequenceRepository generatedIdSequenceRepository;

    @Retryable(
            maxAttempts = 5,
            retryFor = ObjectOptimisticLockingFailureException.class
    )
    @Transactional
    public String getNextSequence(String prefix, int digit) {

        GeneratedIdSequenceEntity seq = generatedIdSequenceRepository.findById(prefix)
                .orElseGet(() -> initialPrefixId(prefix));

        Integer id = seq.getNextId();
        log.info("got next sequence id for prefix {} : {}", prefix, id);

        seq.setNextId(id + 1);

        return String.format("%0" + digit + "d", id);
    }

    @Transactional
    public String getNextIdWithMonth(String prefix, int digit) {
        String monthStr = DateUtil.YYYY_MM.format(new Date());
        prefix = prefix + monthStr;
        String finalPrefix = prefix;
        GeneratedIdSequenceEntity seq = generatedIdSequenceRepository.findById(prefix)
                .orElseGet(() -> initialPrefixId(finalPrefix));

        Integer id = seq.getNextId();
        log.info("got next sequence id for prefix {} : {}", prefix, id);
        seq.setNextId(id + 1);
        return finalPrefix + String.format("%0" + digit + "d", id);
    }

    /**
     * Generates an ID whose sequence starts from 1 for each calendar day.
     * The date is evaluated in the application's business timezone.
     */
    @Transactional
    public String getNextIdWithDay(String prefix, int digit) {
        String dateStr = LocalDate.now(DateUtil.getTimeZone()).format(DateTimeFormatter.BASIC_ISO_DATE);
        String finalPrefix = prefix + dateStr;
        GeneratedIdSequenceEntity seq = generatedIdSequenceRepository.findById(finalPrefix)
                .orElseGet(() -> initialPrefixId(finalPrefix));

        Integer id = seq.getNextId();
        log.info("got next daily sequence id for prefix {} : {}", finalPrefix, id);
        seq.setNextId(id + 1);
        return finalPrefix + String.format("%0" + digit + "d", id);
    }

    private GeneratedIdSequenceEntity initialPrefixId(String prefix) {
        GeneratedIdSequenceEntity e = new GeneratedIdSequenceEntity();
        e.setPrefix(prefix);
        e.setNextId(1);
        return generatedIdSequenceRepository.save(e);
    }
}
