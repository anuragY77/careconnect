package com.careconnect.clinical.api;

import jakarta.validation.constraints.NotNull;

public record AddAddendumRequest(@NotNull String body) {
}