package com.careconnect.scheduling.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;

@Component
public class CheckInPolicy {

    public enum Timing {
        OPEN,
        TOO_EARLY,
        TOO_LATE
    }

    private final SchedulingProperties properties;

    public CheckInPolicy(SchedulingProperties properties) {
        this.properties = properties;
    }

    public Timing timing(Instant now, Instant slotStart, Instant slotEnd) {
        if (now.isBefore(slotStart.minus(Duration.ofMinutes(properties.getCheckInEarlyMinutes())))) {
            return Timing.TOO_EARLY;
        }
        if (now.isAfter(slotEnd.plus(Duration.ofMinutes(properties.getCheckInLateMinutes())))) {
            return Timing.TOO_LATE;
        }
        return Timing.OPEN;
    }
}