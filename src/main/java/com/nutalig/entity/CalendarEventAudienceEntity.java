package com.nutalig.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "calendar_event_audience",
        uniqueConstraints = @UniqueConstraint(name = "uk_calendar_event_audience_key",
                columnNames = {"calendar_event_id", "audience_key"}))
public class CalendarEventAudienceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "calendar_event_id", nullable = false)
    private CalendarEventEntity calendarEvent;

    @Column(name = "audience_type", nullable = false, length = 20)
    private String audienceType;

    @Column(name = "audience_key", nullable = false, length = 255)
    private String audienceKey;

    @Column(name = "role_code", length = 100)
    private String roleCode;

    @Column(name = "user_id", length = 100)
    private String userId;
}
