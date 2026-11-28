package com.careconnect.scheduling.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CancelAppointmentRequest(
    @NotNull Long version,
    @NotBlank @Size(max = 255) String reason) {
}