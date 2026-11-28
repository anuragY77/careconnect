package com.careconnect.scheduling.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class AppointmentTest {

    private static final Instant START = Instant.parse("2030-01-07T09:00:00Z");
    private static final Instant END = Instant.parse("2030-01-07T09:30:00Z");

    @Test
    void aNewAppointmentIsBookedWithATrimmedReason() {
        Appointment a = Appointment.book(5L, 7L, START, END, "  Follow-up  ", 3L);

        assertThat(a.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(a.getPatientId()).isEqualTo(5L);
        assertThat(a.getProviderId()).isEqualTo(7L);
        assertThat(a.getBookedBy()).isEqualTo(3L);
        assertThat(a.getSlotStart()).isEqualTo(START);
        assertThat(a.getSlotEnd()).isEqualTo(END);
        assertThat(a.getReason()).isEqualTo("Follow-up");
    }

    @Test
    void aMissingOrBlankReasonIsStoredAsNull() {
        assertThat(Appointment.book(5L, 7L, START, END, null, 3L).getReason()).isNull();
        assertThat(Appointment.book(5L, 7L, START, END, "   ", 3L).getReason()).isNull();
    }

    @Test
    void anEndThatIsNotAfterTheStartIsRejected() {
        assertThatThrownBy(() -> Appointment.book(5L, 7L, START, START, null, 3L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Appointment.book(5L, 7L, START, START.minusSeconds(60), null, 3L))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Appointment.book(5L, 7L, null, END, null, 3L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aReasonLongerThanTheLimitIsRejected() {
        assertThat(Appointment.book(5L, 7L, START, END, "x".repeat(255), 3L).getReason()).hasSize(255);
        assertThatThrownBy(() -> Appointment.book(5L, 7L, START, END, "x".repeat(256), 3L))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cancellingRecordsTheReasonTheTimeTheActorAndTheLateFlag() {
        Appointment a = Appointment.book(5L, 7L, START, END, null, 3L);
        Instant at = Instant.parse("2030-01-06T12:00:00Z");

        a.cancel("  Patient unwell  ", at, 9L, true);

        assertThat(a.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(a.getCancelledReason()).isEqualTo("Patient unwell");
        assertThat(a.getCancelledAt()).isEqualTo(at);
        assertThat(a.getCancelledBy()).isEqualTo(9L);
        assertThat(a.isLateCancellation()).isTrue();
    }

    @Test
    void cancellingNeedsAReasonAndABookedAppointment() {
        Appointment a = Appointment.book(5L, 7L, START, END, null, 3L);
        Instant at = Instant.parse("2030-01-06T12:00:00Z");

        assertThatThrownBy(() -> a.cancel(null, at, 9L, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.cancel("   ", at, 9L, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.cancel("x".repeat(256), at, 9L, false)).isInstanceOf(IllegalArgumentException.class);
        a.cancel("Moved away", at, 9L, false);
        assertThatThrownBy(() -> a.cancel("Again", at, 9L, false)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void movingChangesTheSlotAndKeepsTheStatus() {
        Appointment a = Appointment.book(5L, 7L, START, END, null, 3L);
        Instant newStart = Instant.parse("2030-01-08T10:00:00Z");

        a.moveTo(newStart, newStart.plusSeconds(1800));

        assertThat(a.getSlotStart()).isEqualTo(newStart);
        assertThat(a.getSlotEnd()).isEqualTo(newStart.plusSeconds(1800));
        assertThat(a.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
    }

    @Test
    void movingNeedsAValidSlotAndABookedAppointment() {
        Appointment a = Appointment.book(5L, 7L, START, END, null, 3L);

        assertThatThrownBy(() -> a.moveTo(END, START)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> a.moveTo(null, END)).isInstanceOf(IllegalArgumentException.class);
        a.cancel("Moved away", Instant.parse("2030-01-06T12:00:00Z"), 9L, false);
        assertThatThrownBy(() -> a.moveTo(START, END)).isInstanceOf(IllegalStateException.class);
    }
}