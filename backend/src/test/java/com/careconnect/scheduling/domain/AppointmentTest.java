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
}
