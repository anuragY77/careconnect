package com.careconnect.clinical.service;

import java.time.Instant;

import com.careconnect.clinical.domain.Encounter;
import com.careconnect.clinical.domain.EncounterStatus;

public record EncounterView(long encounterId, long appointmentId, long patientId, long providerId,
                            EncounterStatus status, long openedBy, Instant openedAt, Instant closedAt, long version) {

    static EncounterView from(Encounter e) {
        return new EncounterView(e.getId(), e.getAppointmentId(), e.getPatientId(), e.getProviderId(), e.getStatus(),
            e.getOpenedBy(), e.getOpenedAt(), e.getClosedAt(), e.getVersion());
    }
}