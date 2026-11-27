package com.careconnect.scheduling.api;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BookAppointmentRequest(
    @NotNull Long patientId,
    @NotNull Long providerId,
    @NotNull Instant slotStart,
    @Size(max = 255) String reason) {
}
