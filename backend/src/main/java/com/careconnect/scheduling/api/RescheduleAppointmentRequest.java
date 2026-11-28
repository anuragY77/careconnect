package com.careconnect.scheduling.api;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;

public record RescheduleAppointmentRequest(
    @NotNull Long version,
    @NotNull Instant slotStart) {
}