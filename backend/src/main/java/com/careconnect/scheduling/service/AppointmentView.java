package com.careconnect.scheduling.service;

import java.time.Instant;

import com.careconnect.scheduling.domain.Appointment;
import com.careconnect.scheduling.domain.AppointmentStatus;

public record AppointmentView(long appointmentId, long patientId, long providerId, Instant slotStart, Instant slotEnd,
                              String reason, AppointmentStatus status, long bookedBy, long version) {

    static AppointmentView from(Appointment a) {
        return new AppointmentView(a.getId(), a.getPatientId(), a.getProviderId(), a.getSlotStart(), a.getSlotEnd(),
            a.getReason(), a.getStatus(), a.getBookedBy(), a.getVersion());
    }
}
