package com.careconnect.clinical.api;

import jakarta.validation.constraints.NotNull;

public record RemoveDiagnosisRequest(@NotNull Long version) {
}