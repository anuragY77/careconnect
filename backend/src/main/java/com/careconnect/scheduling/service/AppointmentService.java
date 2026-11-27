package com.careconnect.scheduling.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.careconnect.audit.domain.AuditAction;
import com.careconnect.audit.domain.AuditOutcome;
import com.careconnect.audit.service.AuditEntry;
import com.careconnect.audit.service.AuditService;
import com.careconnect.auth.service.ProviderDirectory;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.patient.service.PatientDirectory;
import com.careconnect.patient.service.PatientRef;
import com.careconnect.scheduling.domain.Appointment;
import com.careconnect.scheduling.domain.ProviderAvailability;
import com.careconnect.scheduling.repository.AppointmentRepository;
import com.careconnect.scheduling.repository.ProviderAvailabilityRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppointmentService {

    static final String NO_OVERLAP_CONSTRAINT = "ex_appointment_no_overlap";

    private final AppointmentRepository appointments;
    private final ProviderAvailabilityRepository availability;
    private final ProviderDirectory providers;
    private final PatientDirectory patients;
    private final AuditService audit;
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, ProviderAvailabilityRepository availability,
                              ProviderDirectory providers, PatientDirectory patients, AuditService audit, Clock clock) {
        this.appointments = appointments;
        this.availability = availability;
        this.providers = providers;
        this.patients = patients;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public AppointmentView book(long actingUserId, long patientId, long providerId, Instant slotStart, String reason) {
        if (providers.find(providerId).isEmpty()) {
            throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Provider not found.");
        }
        PatientRef patient = patients.find(patientId)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Patient not found."));
        if (!patient.active()) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "An inactive patient cannot be booked.");
        }
        if (slotStart == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The slot start is required.");
        }
        String cleanedReason = reason == null ? null : reason.trim();
        if (cleanedReason != null && cleanedReason.length() > Appointment.MAX_REASON_LENGTH) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                "The reason can be at most " + Appointment.MAX_REASON_LENGTH + " characters.");
        }
        if (slotStart.isBefore(clock.instant())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The slot has already started.");
        }
        Instant slotEnd = offeredSlotEnd(providerId, slotStart);
        if (appointments.existsHoldingOverlapping(providerId, slotStart, slotEnd)) {
            throw slotTaken();
        }
        Appointment saved;
        try {
            saved = appointments.saveAndFlush(
                Appointment.book(patientId, providerId, slotStart, slotEnd, cleanedReason, actingUserId));
        } catch (RuntimeException e) {
            if (isOverlap(e)) {
                throw slotTaken();
            }
            throw e;
        }
        audit.record(AuditEntry.of(AuditAction.APPOINTMENT_BOOKED, AuditOutcome.SUCCESS)
            .on("APPOINTMENT", saved.getId())
            .patient(patientId)
            .detail("providerId", providerId)
            .detail("slotStart", slotStart.toString())
            .detail("slotEnd", slotEnd.toString()));
        return AppointmentView.from(saved);
    }

    @Transactional(readOnly = true)
    public AppointmentView get(long appointmentId) {
        return appointments.findById(appointmentId).map(AppointmentView::from)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Appointment not found."));
    }

    private Instant offeredSlotEnd(long providerId, Instant slotStart) {
        for (ProviderAvailability window : availability.findActiveCovering(providerId, slotStart)) {
            Duration step = Duration.ofMinutes(window.getSlotMinutes());
            Duration offset = Duration.between(window.getStartTime(), slotStart);
            if (offset.toSeconds() % step.toSeconds() == 0 && offset.getNano() == 0
                && !slotStart.plus(step).isAfter(window.getEndTime())) {
                return slotStart.plus(step);
            }
        }
        throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "That time is not an offered slot for the provider.");
    }

    private static boolean isOverlap(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(NO_OVERLAP_CONSTRAINT)) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    private static ApiException slotTaken() {
        return new ApiException(ErrorCode.SLOT_TAKEN, "That slot has just been booked. Please choose another.");
    }
}
