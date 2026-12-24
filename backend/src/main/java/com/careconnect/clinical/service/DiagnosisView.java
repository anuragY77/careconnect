package com.careconnect.clinical.service;

import java.time.Instant;

import com.careconnect.clinical.domain.Diagnosis;
import com.careconnect.clinical.domain.DiagnosisStatus;

public record DiagnosisView(long diagnosisId, long encounterId, long patientId, String icd10Code, String description,
                            boolean primary, DiagnosisStatus status, long recordedBy, Instant recordedAt,
                            Long removedBy, Instant removedAt, long version) {

    static DiagnosisView from(Diagnosis d) {
        return new DiagnosisView(d.getId(), d.getEncounterId(), d.getPatientId(), d.getIcd10Code(),
            d.getDescription(), d.isPrimaryDiagnosis(), d.getStatus(), d.getRecordedBy(), d.getRecordedAt(),
            d.getRemovedBy(), d.getRemovedAt(), d.getVersion());
    }
}