package com.careconnect.clinical.api;

import java.time.Instant;

import com.careconnect.clinical.domain.DiagnosisStatus;
import com.careconnect.clinical.service.DiagnosisView;

public record DiagnosisResponse(long diagnosisId, long encounterId, long patientId, String icd10Code,
                                String description, boolean primary, DiagnosisStatus status, long recordedBy,
                                Instant recordedAt, Long removedBy, Instant removedAt, long version) {

    static DiagnosisResponse from(DiagnosisView v) {
        return new DiagnosisResponse(v.diagnosisId(), v.encounterId(), v.patientId(), v.icd10Code(), v.description(),
            v.primary(), v.status(), v.recordedBy(), v.recordedAt(), v.removedBy(), v.removedAt(), v.version());
    }
}