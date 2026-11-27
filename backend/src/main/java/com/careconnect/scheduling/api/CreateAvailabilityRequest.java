package com.careconnect.scheduling.api;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;

public record CreateAvailabilityRequest(
    @NotNull Instant startTime,
    @NotNull Instant endTime,
    @NotNull Integer slotMinutes) {
}