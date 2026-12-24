package com.careconnect.clinical.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AddDiagnosisRequest(@NotBlank @Size(max = 10) String icd10Code, boolean primary) {
}