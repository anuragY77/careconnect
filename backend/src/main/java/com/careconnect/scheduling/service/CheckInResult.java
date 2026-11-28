package com.careconnect.scheduling.service;

import com.careconnect.clinical.service.EncounterView;

public record CheckInResult(AppointmentView appointment, EncounterView encounter) {
}