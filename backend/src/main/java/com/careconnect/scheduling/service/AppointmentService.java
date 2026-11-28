package com.careconnect.scheduling.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.careconnect.audit.domain.AuditAction;
import com.careconnect.audit.domain.AuditOutcome;
import com.careconnect.audit.service.AuditEntry;
import com.careconnect.audit.service.AuditService;
import com.careconnect.auth.service.ProviderDirectory;
import com.careconnect.clinical.service.EncounterService;
import com.careconnect.clinical.service.EncounterView;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.patient.service.PatientDirectory;
import com.careconnect.patient.service.PatientRef;
import com.careconnect.scheduling.domain.Appointment;
import com.careconnect.scheduling.domain.AppointmentStatus;
import com.careconnect.scheduling.domain.ProviderAvailability;
import com.careconnect.scheduling.repository.AppointmentRepository;
import com.careconnect.scheduling.repository.ProviderAvailabilityRepository;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AppointmentService {

    static final String NO_OVERLAP_CONSTRAINT = "ex_appointment_no_overlap";

    private final AppointmentRepository appointments;
    private final ProviderAvailabilityRepository availability;
    private final ProviderDirectory providers;
    private final PatientDirectory patients;
    private final LateCancellationPolicy lateCancellation;
    private final CheckInPolicy checkInPolicy;
    private final EncounterService encounters;
    private final AuditService audit;
    private final Clock clock;

    public AppointmentService(AppointmentRepository appointments, ProviderAvailabilityRepository availability,
                              ProviderDirectory providers, PatientDirectory patients,
                              LateCancellationPolicy lateCancellation, CheckInPolicy checkInPolicy,
                              EncounterService encounters, AuditService audit, Clock clock) {
        this.appointments = appointments;
        this.availability = availability;
        this.providers = providers;
        this.patients = patients;
        this.lateCancellation = lateCancellation;
        this.checkInPolicy = checkInPolicy;
        this.encounters = encounters;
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
        Appointment saved = flush(Appointment.book(patientId, providerId, slotStart, slotEnd, cleanedReason, actingUserId));
        audit.record(AuditEntry.of(AuditAction.APPOINTMENT_BOOKED, AuditOutcome.SUCCESS)
            .on("APPOINTMENT", saved.getId())
            .patient(patientId)
            .detail("providerId", providerId)
            .detail("slotStart", slotStart.toString())
            .detail("slotEnd", slotEnd.toString()));
        return AppointmentView.from(saved);
    }

    @Transactional
    public AppointmentView reschedule(long actingUserId, long appointmentId, long expectedVersion, Instant newSlotStart) {
        Appointment appointment = load(appointmentId);
        requireVersion(appointment, expectedVersion);
        requireBooked(appointment, "rescheduled");
        if (newSlotStart == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The new slot start is required.");
        }
        if (providers.find(appointment.getProviderId()).isEmpty()) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "The provider is no longer available.");
        }
        if (newSlotStart.isBefore(clock.instant())) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The slot has already started.");
        }
        if (newSlotStart.equals(appointment.getSlotStart())) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "The appointment is already at this slot.");
        }
        Instant newSlotEnd = offeredSlotEnd(appointment.getProviderId(), newSlotStart);
        if (appointments.existsHoldingOverlappingExcluding(appointment.getProviderId(), newSlotStart, newSlotEnd,
            appointment.getId())) {
            throw slotTaken();
        }
        Instant previousStart = appointment.getSlotStart();
        appointment.moveTo(newSlotStart, newSlotEnd);
        flush(appointment);
        audit.record(AuditEntry.of(AuditAction.APPOINTMENT_RESCHEDULED, AuditOutcome.SUCCESS)
            .on("APPOINTMENT", appointment.getId())
            .patient(appointment.getPatientId())
            .detail("providerId", appointment.getProviderId())
            .detail("slotStartBefore", previousStart.toString())
            .detail("slotStartAfter", newSlotStart.toString()));
        return AppointmentView.from(appointment);
    }

    @Transactional
    public AppointmentView cancel(long actingUserId, long appointmentId, long expectedVersion, String reason) {
        Appointment appointment = load(appointmentId);
        requireVersion(appointment, expectedVersion);
        requireBooked(appointment, "cancelled");
        String cleaned = reason == null ? null : reason.trim();
        if (cleaned == null || cleaned.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "A reason is required.");
        }
        if (cleaned.length() > Appointment.MAX_REASON_LENGTH) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                "The reason can be at most " + Appointment.MAX_REASON_LENGTH + " characters.");
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        boolean late = lateCancellation.isLate(now, appointment.getSlotStart());
        appointment.cancel(cleaned, now, actingUserId, late);
        flush(appointment);
        audit.record(AuditEntry.of(AuditAction.APPOINTMENT_CANCELLED, AuditOutcome.SUCCESS)
            .on("APPOINTMENT", appointment.getId())
            .patient(appointment.getPatientId())
            .detail("providerId", appointment.getProviderId())
            .detail("slotStart", appointment.getSlotStart().toString())
            .detail("lateCancellation", late));
        return AppointmentView.from(appointment);
    }

    @Transactional
    public CheckInResult checkIn(long actingUserId, long appointmentId, long expectedVersion) {
        Appointment appointment = load(appointmentId);
        requireVersion(appointment, expectedVersion);
        requireBooked(appointment, "checked in");
        PatientRef patient = patients.find(appointment.getPatientId())
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Patient not found."));
        if (!patient.active()) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION, "An inactive patient cannot be checked in.");
        }
        switch (checkInPolicy.timing(clock.instant(), appointment.getSlotStart(), appointment.getSlotEnd())) {
            case TOO_EARLY -> throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                "Check-in is not open yet for this appointment.");
            case TOO_LATE -> throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                "The check-in window for this appointment has passed.");
            case OPEN -> { }
        }
        appointment.checkIn();
        flush(appointment);
        EncounterView encounter = encounters.open(actingUserId, appointment.getId(), appointment.getPatientId(),
            appointment.getProviderId());
        audit.record(AuditEntry.of(AuditAction.APPOINTMENT_CHECKED_IN, AuditOutcome.SUCCESS)
            .on("APPOINTMENT", appointment.getId())
            .patient(appointment.getPatientId())
            .detail("providerId", appointment.getProviderId())
            .detail("encounterId", encounter.encounterId()));
        return new CheckInResult(AppointmentView.from(appointment), encounter);
    }

    @Transactional(readOnly = true)
    public AppointmentView get(long appointmentId) {
        return AppointmentView.from(load(appointmentId));
    }

    private Appointment load(long appointmentId) {
        return appointments.findById(appointmentId)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Appointment not found."));
    }

    private static void requireVersion(Appointment appointment, long expectedVersion) {
        if (appointment.getVersion() != expectedVersion) {
            throw staleVersion();
        }
    }

    private static ApiException staleVersion() {
        return new ApiException(ErrorCode.OPTIMISTIC_LOCK_CONFLICT,
            "The appointment was changed by someone else. Reload it and try again.");
    }

    private static void requireBooked(Appointment appointment, String action) {
        if (appointment.getStatus() != AppointmentStatus.BOOKED) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                "Only a booked appointment can be " + action + ".");
        }
    }

    private Appointment flush(Appointment appointment) {
        try {
            return appointments.saveAndFlush(appointment);
        } catch (RuntimeException e) {
            if (isOverlap(e)) {
                throw slotTaken();
            }
            if (e instanceof OptimisticLockingFailureException) {
                throw staleVersion();
            }
            throw e;
        }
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