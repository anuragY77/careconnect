package com.careconnect.scheduling.api;

import jakarta.validation.constraints.NotNull;

public record CheckInRequest(@NotNull Long version) {
}