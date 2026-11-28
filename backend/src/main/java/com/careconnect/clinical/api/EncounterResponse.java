package com.careconnect.clinical.api;

import java.time.Instant;

import com.careconnect.clinical.domain.EncounterStatus;
import com.careconnect.clinical.service.EncounterView;

public record EncounterResponse(long encounterId, long appointmentId, long patientId, long providerId,
                                EncounterStatus status, long openedBy, Instant openedAt, Instant closedAt, long version) {

    static EncounterResponse from(EncounterView v) {
        return new EncounterResponse(v.encounterId(), v.appointmentId(), v.patientId(), v.providerId(), v.status(),
            v.openedBy(), v.openedAt(), v.closedAt(), v.version());
    }
}