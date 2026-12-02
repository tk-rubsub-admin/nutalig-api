package com.nutalig.repository;

import com.nutalig.entity.CalendarEventAudienceEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CalendarEventAudienceRepository extends JpaRepository<CalendarEventAudienceEntity, Long> {
    void deleteAllByCalendarEvent_Id(Long calendarEventId);
}
