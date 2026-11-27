package com.careconnect.scheduling.api;

import java.time.Instant;

import com.careconnect.scheduling.domain.AppointmentStatus;
import com.careconnect.scheduling.service.AppointmentView;

public record AppointmentResponse(long appointmentId, long patientId, long providerId, Instant slotStart, Instant slotEnd,
                                  String reason, AppointmentStatus status, long bookedBy, long version) {

    static AppointmentResponse from(AppointmentView v) {
        return new AppointmentResponse(v.appointmentId(), v.patientId(), v.providerId(), v.slotStart(), v.slotEnd(),
            v.reason(), v.status(), v.bookedBy(), v.version());
    }
}
