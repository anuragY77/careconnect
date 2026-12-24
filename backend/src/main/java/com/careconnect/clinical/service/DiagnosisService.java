package com.careconnect.clinical.service;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.careconnect.audit.domain.AuditAction;
import com.careconnect.audit.domain.AuditOutcome;
import com.careconnect.audit.service.AuditEntry;
import com.careconnect.audit.service.AuditService;
import com.careconnect.clinical.domain.Diagnosis;
import com.careconnect.clinical.domain.DiagnosisStatus;
import com.careconnect.clinical.domain.Encounter;
import com.careconnect.clinical.domain.EncounterStatus;
import com.careconnect.clinical.repository.DiagnosisRepository;
import com.careconnect.clinical.repository.EncounterRepository;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.patient.service.Icd10Service;
import com.careconnect.patient.service.Icd10View;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DiagnosisService {

    private final DiagnosisRepository diagnoses;
    private final EncounterRepository encounters;
    private final Icd10Service icd10;
    private final AuditService audit;
    private final Clock clock;

    public DiagnosisService(DiagnosisRepository diagnoses, EncounterRepository encounters, Icd10Service icd10,
                            AuditService audit, Clock clock) {
        this.diagnoses = diagnoses;
        this.encounters = encounters;
        this.icd10 = icd10;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public DiagnosisView add(long actingUserId, long encounterId, String icd10Code, boolean primary) {
        Encounter encounter = loadEncounter(encounterId);
        requireProvider(encounter, actingUserId);
        requireOpen(encounter);
        Icd10View entry = icd10.find(icd10Code)
            .orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "Unknown ICD-10 code."));
        if (diagnoses.existsByEncounterIdAndIcd10CodeAndStatus(encounterId, entry.code(), DiagnosisStatus.ACTIVE)) {
            throw new ApiException(ErrorCode.CONFLICT, "This diagnosis is already recorded for the encounter.");
        }
        if (primary && diagnoses.existsByEncounterIdAndStatusAndPrimaryDiagnosis(encounterId, DiagnosisStatus.ACTIVE, true)) {
            throw new ApiException(ErrorCode.CONFLICT, "The encounter already has a primary diagnosis.");
        }
        Diagnosis saved;
        try {
            saved = diagnoses.saveAndFlush(Diagnosis.record(encounterId, encounter.getPatientId(), entry.code(),
                entry.description(), primary, actingUserId));
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(ErrorCode.CONFLICT, "This diagnosis conflicts with one already recorded.");
        }
        audit.record(AuditEntry.of(AuditAction.DIAGNOSIS_ADDED, AuditOutcome.SUCCESS)
            .on("DIAGNOSIS", saved.getId())
            .patient(saved.getPatientId())
            .detail("encounterId", encounterId));
        return DiagnosisView.from(saved);
    }

    @Transactional
    public DiagnosisView remove(long actingUserId, long encounterId, long diagnosisId, long expectedVersion) {
        Encounter encounter = loadEncounter(encounterId);
        requireProvider(encounter, actingUserId);
        requireOpen(encounter);
        Diagnosis diagnosis = diagnoses.findByIdAndEncounterId(diagnosisId, encounterId)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Diagnosis not found."));
        if (diagnosis.getVersion() != expectedVersion) {
            throw staleVersion();
        }
        if (diagnosis.getStatus() != DiagnosisStatus.ACTIVE) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "The diagnosis is already removed.");
        }
        diagnosis.remove(actingUserId, clock.instant().truncatedTo(ChronoUnit.MICROS));
        Diagnosis saved;
        try {
            saved = diagnoses.saveAndFlush(diagnosis);
        } catch (OptimisticLockingFailureException e) {
            throw staleVersion();
        }
        audit.record(AuditEntry.of(AuditAction.DIAGNOSIS_REMOVED, AuditOutcome.SUCCESS)
            .on("DIAGNOSIS", saved.getId())
            .patient(saved.getPatientId())
            .detail("encounterId", encounterId));
        return DiagnosisView.from(saved);
    }

    @Transactional
    public List<DiagnosisView> list(long encounterId) {
        Encounter encounter = loadEncounter(encounterId);
        List<DiagnosisView> views = diagnoses.findByEncounterIdOrderByRecordedAtAscIdAsc(encounterId).stream()
            .map(DiagnosisView::from).toList();
        audit.record(AuditEntry.of(AuditAction.DIAGNOSES_VIEWED, AuditOutcome.SUCCESS)
            .on("ENCOUNTER", encounterId)
            .patient(encounter.getPatientId())
            .detail("count", views.size()));
        return views;
    }

    private Encounter loadEncounter(long encounterId) {
        return encounters.findById(encounterId)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Encounter not found."));
    }

    private static void requireProvider(Encounter encounter, long actingUserId) {
        if (encounter.getProviderId() != actingUserId) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Only the provider of this encounter can change its diagnoses.");
        }
    }

    private static void requireOpen(Encounter encounter) {
        if (encounter.getStatus() != EncounterStatus.OPEN) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "The encounter is closed.");
        }
    }

    private static ApiException staleVersion() {
        return new ApiException(ErrorCode.OPTIMISTIC_LOCK_CONFLICT,
            "The diagnosis was changed by someone else. Reload it and try again.");
    }
}