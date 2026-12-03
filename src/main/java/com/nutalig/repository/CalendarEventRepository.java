package com.nutalig.repository;

import com.nutalig.constant.CalendarEventType;
import com.nutalig.entity.CalendarEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.List;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

@Repository
public interface CalendarEventRepository extends JpaRepository<CalendarEventEntity, Long> {

    List<CalendarEventEntity> findAllByActiveTrueAndEventTypeNotOrderByStartAtAsc(
            CalendarEventType eventType
    );

    @Query("""
            SELECT DISTINCT e FROM CalendarEventEntity e
            LEFT JOIN e.audiences a
            WHERE e.active = true AND e.eventType <> :privateType
              AND (a.id IS NULL OR a.userId = :userId OR a.roleCode = :roleCode)
            ORDER BY e.startAt ASC
            """)
    List<CalendarEventEntity> findVisibleEvents(
            @Param("privateType") CalendarEventType privateType,
            @Param("userId") String userId,
            @Param("roleCode") String roleCode
    );

    @Query("""
            SELECT DISTINCT e FROM CalendarEventEntity e
            LEFT JOIN e.audiences a
            WHERE e.active = true AND e.eventType <> :privateType
              AND (a.id IS NULL OR a.userId = :userId OR a.roleCode = :roleCode)
              AND e.startAt <= :rangeEnd AND e.endAt >= :rangeStart
            ORDER BY e.startAt ASC
            """)
    List<CalendarEventEntity> findVisibleEventsInRange(
            @Param("privateType") CalendarEventType privateType,
            @Param("userId") String userId,
            @Param("roleCode") String roleCode,
            @Param("rangeEnd") ZonedDateTime rangeEnd,
            @Param("rangeStart") ZonedDateTime rangeStart
    );

    java.util.Optional<CalendarEventEntity> findFirstBySourceModuleAndSourceIdAndEventType(
            String sourceModule, String sourceId, CalendarEventType eventType);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT e
            FROM CalendarEventEntity e
            WHERE e.sourceModule = :sourceModule
              AND e.sourceId = :sourceId
              AND e.eventType = :eventType
            ORDER BY e.id ASC
            """)
    List<CalendarEventEntity> findAllBySourceModuleAndSourceIdAndEventTypeForUpdate(
            @Param("sourceModule") String sourceModule,
            @Param("sourceId") String sourceId,
            @Param("eventType") CalendarEventType eventType
    );

    List<CalendarEventEntity> findAllByActiveTrueAndEventTypeNotAndStartAtLessThanEqualAndEndAtGreaterThanEqualOrderByStartAtAsc(
            CalendarEventType eventType,
            ZonedDateTime rangeEnd,
            ZonedDateTime rangeStart
    );

    List<CalendarEventEntity> findAllByActiveTrueAndEventTypeAndStartAtLessThanEqualAndEndAtGreaterThanEqualOrderByStartAtAsc(
            CalendarEventType eventType,
            ZonedDateTime rangeEnd,
            ZonedDateTime rangeStart
    );

    List<CalendarEventEntity> findAllByActiveTrueAndEventTypeAndCreatedByOrderByStartAtAsc(
            CalendarEventType eventType,
            String createdBy
    );

    List<CalendarEventEntity> findAllByActiveTrueAndEventTypeAndCreatedByAndStartAtLessThanEqualAndEndAtGreaterThanEqualOrderByStartAtAsc(
            CalendarEventType eventType,
            String createdBy,
            ZonedDateTime rangeEnd,
            ZonedDateTime rangeStart
    );

    java.util.Optional<CalendarEventEntity> findByIdAndActiveTrueAndEventTypeAndCreatedBy(
            Long id,
            CalendarEventType eventType,
            String createdBy
    );
}
