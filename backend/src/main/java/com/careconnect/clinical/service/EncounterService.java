package com.careconnect.clinical.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.careconnect.audit.domain.AuditAction;
import com.careconnect.audit.domain.AuditOutcome;
import com.careconnect.audit.service.AuditEntry;
import com.careconnect.audit.service.AuditService;
import com.careconnect.clinical.domain.Encounter;
import com.careconnect.clinical.repository.EncounterRepository;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EncounterService {

    private final EncounterRepository encounters;
    private final AuditService audit;
    private final Clock clock;

    public EncounterService(EncounterRepository encounters, AuditService audit, Clock clock) {
        this.encounters = encounters;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public EncounterView open(long actingUserId, long appointmentId, long patientId, long providerId) {
        if (encounters.findByAppointmentId(appointmentId).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, "An encounter is already open for this appointment.");
        }
        Instant openedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Encounter saved = encounters.saveAndFlush(
            Encounter.open(appointmentId, patientId, providerId, actingUserId, openedAt));
        audit.record(AuditEntry.of(AuditAction.ENCOUNTER_OPENED, AuditOutcome.SUCCESS)
            .on("ENCOUNTER", saved.getId())
            .patient(patientId)
            .detail("appointmentId", appointmentId)
            .detail("providerId", providerId));
        return EncounterView.from(saved);
    }

    @Transactional(readOnly = true)
    public EncounterView get(long encounterId) {
        return encounters.findById(encounterId).map(EncounterView::from)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Encounter not found."));
    }
}