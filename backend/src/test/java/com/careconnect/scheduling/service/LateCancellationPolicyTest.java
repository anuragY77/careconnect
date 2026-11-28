package com.careconnect.scheduling.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class LateCancellationPolicyTest {

    private static final Instant NOW = Instant.parse("2030-01-07T09:00:00Z");

    private static LateCancellationPolicy policy(long hours) {
        SchedulingProperties properties = new SchedulingProperties();
        properties.setLateCancelHours(hours);
        return new LateCancellationPolicy(properties);
    }

    @Test
    void aCancellationWellBeforeTheWindowIsNotLate() {
        assertThat(policy(24).isLate(NOW, NOW.plus(Duration.ofHours(48)))).isFalse();
    }

    @Test
    void aCancellationInsideTheWindowIsLate() {
        assertThat(policy(24).isLate(NOW, NOW.plus(Duration.ofHours(23)))).isTrue();
        assertThat(policy(24).isLate(NOW, NOW.plus(Duration.ofHours(24)).minusSeconds(1))).isTrue();
    }

    @Test
    void aCancellationExactlyAtTheWindowEdgeIsNotLate() {
        assertThat(policy(24).isLate(NOW, NOW.plus(Duration.ofHours(24)))).isFalse();
    }

    @Test
    void aCancellationAfterTheSlotStartedIsLate() {
        assertThat(policy(24).isLate(NOW, NOW.minus(Duration.ofMinutes(5)))).isTrue();
    }

    @Test
    void aZeroHourWindowOnlyFlagsSlotsThatAlreadyStarted() {
        assertThat(policy(0).isLate(NOW, NOW.plusSeconds(1))).isFalse();
        assertThat(policy(0).isLate(NOW, NOW)).isFalse();
        assertThat(policy(0).isLate(NOW, NOW.minusSeconds(1))).isTrue();
    }
}