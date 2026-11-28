package com.careconnect.scheduling.repository;

import java.time.Instant;
import java.util.List;

import com.careconnect.scheduling.domain.Appointment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    @Query("select count(a) > 0 from Appointment a where a.providerId = :providerId "
        + "and a.status not in (com.careconnect.scheduling.domain.AppointmentStatus.CANCELLED, "
        + "com.careconnect.scheduling.domain.AppointmentStatus.NO_SHOW) "
        + "and a.slotStart < :end and a.slotEnd > :start")
    boolean existsHoldingOverlapping(@Param("providerId") Long providerId, @Param("start") Instant start,
                                     @Param("end") Instant end);

    @Query("select count(a) > 0 from Appointment a where a.providerId = :providerId and a.id <> :excludedId "
        + "and a.status not in (com.careconnect.scheduling.domain.AppointmentStatus.CANCELLED, "
        + "com.careconnect.scheduling.domain.AppointmentStatus.NO_SHOW) "
        + "and a.slotStart < :end and a.slotEnd > :start")
    boolean existsHoldingOverlappingExcluding(@Param("providerId") Long providerId, @Param("start") Instant start,
                                              @Param("end") Instant end, @Param("excludedId") Long excludedId);

    @Query("select a from Appointment a where a.providerId = :providerId "
        + "and a.status not in (com.careconnect.scheduling.domain.AppointmentStatus.CANCELLED, "
        + "com.careconnect.scheduling.domain.AppointmentStatus.NO_SHOW) "
        + "and a.slotStart < :to and a.slotEnd > :from order by a.slotStart")
    List<Appointment> findHoldingInRange(@Param("providerId") Long providerId, @Param("from") Instant from,
                                         @Param("to") Instant to);
}