package com.careconnect.scheduling.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class AppointmentCheckInTest {

    private static final Instant START = Instant.parse("2030-01-07T09:00:00Z");
    private static final Instant END = Instant.parse("2030-01-07T09:30:00Z");

    private static Appointment booked() {
        return Appointment.book(5L, 7L, START, END, null, 3L);
    }

    @Test
    void checkingInMovesABookedAppointmentToCheckedIn() {
        Appointment a = booked();

        a.checkIn();

        assertThat(a.getStatus()).isEqualTo(AppointmentStatus.CHECKED_IN);
        assertThat(a.getSlotStart()).isEqualTo(START);
    }

    @Test
    void aCancelledOrCheckedInAppointmentCannotCheckIn() {
        Appointment cancelled = booked();
        cancelled.cancel("Moved away", Instant.parse("2030-01-06T12:00:00Z"), 9L, false);
        Appointment again = booked();
        again.checkIn();

        assertThatThrownBy(cancelled::checkIn).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(again::checkIn).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aCheckedInAppointmentCannotBeCancelledOrMoved() {
        Appointment a = booked();
        a.checkIn();

        assertThatThrownBy(() -> a.cancel("Late", Instant.parse("2030-01-07T09:05:00Z"), 9L, true))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> a.moveTo(END, END.plusSeconds(1800))).isInstanceOf(IllegalStateException.class);
    }
}