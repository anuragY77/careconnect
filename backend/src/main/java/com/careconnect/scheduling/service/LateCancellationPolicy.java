package com.careconnect.scheduling.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;

@Component
public class LateCancellationPolicy {

    private final SchedulingProperties properties;

    public LateCancellationPolicy(SchedulingProperties properties) {
        this.properties = properties;
    }

    public boolean isLate(Instant now, Instant slotStart) {
        return Duration.between(now, slotStart).compareTo(Duration.ofHours(properties.getLateCancelHours())) < 0;
    }
}