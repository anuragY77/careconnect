package com.careconnect.scheduling.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.careconnect.auth.service.ProviderDirectory;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.scheduling.domain.Appointment;
import com.careconnect.scheduling.domain.ProviderAvailability;
import com.careconnect.scheduling.repository.AppointmentRepository;
import com.careconnect.scheduling.repository.ProviderAvailabilityRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SlotService {

    static final Duration MAX_RANGE = Duration.ofDays(14);

    private final ProviderAvailabilityRepository availability;
    private final AppointmentRepository appointments;
    private final ProviderDirectory providers;
    private final Clock clock;

    public SlotService(ProviderAvailabilityRepository availability, AppointmentRepository appointments,
                       ProviderDirectory providers, Clock clock) {
        this.availability = availability;
        this.appointments = appointments;
        this.providers = providers;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<SlotView> list(long providerId, Instant from, Instant to) {
        if (providers.find(providerId).isEmpty()) {
            throw new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Provider not found.");
        }
        if (from == null || to == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The from and to times are required.");
        }
        if (!to.isAfter(from)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The to time must be after the from time.");
        }
        if (Duration.between(from, to).compareTo(MAX_RANGE) > 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "The range can be at most 14 days.");
        }
        Instant now = clock.instant();
        List<Appointment> taken = appointments.findHoldingInRange(providerId, from, to);
        List<SlotView> slots = new ArrayList<>();
        for (ProviderAvailability window : availability.findActiveInRange(providerId, from, to)) {
            Duration step = Duration.ofMinutes(window.getSlotMinutes());
            for (Instant start = window.getStartTime(); !start.plus(step).isAfter(window.getEndTime()); start = start.plus(step)) {
                Instant end = start.plus(step);
                if (!start.isBefore(from) && start.isBefore(to) && !start.isBefore(now) && !isTaken(taken, start, end)) {
                    slots.add(new SlotView(start, end));
                }
            }
        }
        return slots;
    }

    private static boolean isTaken(List<Appointment> taken, Instant start, Instant end) {
        for (Appointment a : taken) {
            if (a.getSlotStart().isBefore(end) && a.getSlotEnd().isAfter(start)) {
                return true;
            }
        }
        return false;
    }
}
