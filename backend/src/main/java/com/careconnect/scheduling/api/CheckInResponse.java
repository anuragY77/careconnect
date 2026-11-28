package com.careconnect.scheduling.api;

import java.time.Instant;

import com.careconnect.scheduling.domain.AppointmentStatus;
import com.careconnect.scheduling.service.CheckInResult;

public record CheckInResponse(long appointmentId, long patientId, long providerId, AppointmentStatus status,
                              long version, long encounterId, Instant encounterOpenedAt) {

    static CheckInResponse from(CheckInResult r) {
        return new CheckInResponse(r.appointment().appointmentId(), r.appointment().patientId(),
            r.appointment().providerId(), r.appointment().status(), r.appointment().version(),
            r.encounter().encounterId(), r.encounter().openedAt());
    }
}