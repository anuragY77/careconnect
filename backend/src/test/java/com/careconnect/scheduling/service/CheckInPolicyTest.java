package com.careconnect.scheduling.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import com.careconnect.scheduling.service.CheckInPolicy.Timing;

import org.junit.jupiter.api.Test;

class CheckInPolicyTest {

    private static final Instant START = Instant.parse("2030-01-07T09:00:00Z");
    private static final Instant END = Instant.parse("2030-01-07T09:30:00Z");

    private static CheckInPolicy policy(long earlyMinutes, long lateMinutes) {
        SchedulingProperties properties = new SchedulingProperties();
        properties.setCheckInEarlyMinutes(earlyMinutes);
        properties.setCheckInLateMinutes(lateMinutes);
        return new CheckInPolicy(properties);
    }

    @Test
    void aTimeInsideTheWindowIsOpen() {
        CheckInPolicy policy = policy(60, 120);

        assertThat(policy.timing(START.minus(Duration.ofMinutes(30)), START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(START, START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(START.plus(Duration.ofMinutes(10)), START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(END.plus(Duration.ofMinutes(45)), START, END)).isEqualTo(Timing.OPEN);
    }

    @Test
    void theEarlyEdgeIsOpenAndOneSecondBeforeItIsTooEarly() {
        CheckInPolicy policy = policy(60, 120);
        Instant edge = START.minus(Duration.ofMinutes(60));

        assertThat(policy.timing(edge, START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(edge.minusSeconds(1), START, END)).isEqualTo(Timing.TOO_EARLY);
        assertThat(policy.timing(START.minus(Duration.ofDays(3)), START, END)).isEqualTo(Timing.TOO_EARLY);
    }

    @Test
    void theLateEdgeIsOpenAndOneSecondAfterItIsTooLate() {
        CheckInPolicy policy = policy(60, 120);
        Instant edge = END.plus(Duration.ofMinutes(120));

        assertThat(policy.timing(edge, START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(edge.plusSeconds(1), START, END)).isEqualTo(Timing.TOO_LATE);
        assertThat(policy.timing(END.plus(Duration.ofDays(3)), START, END)).isEqualTo(Timing.TOO_LATE);
    }

    @Test
    void zeroMinuteWindowsAllowOnlyTheSlotItself() {
        CheckInPolicy policy = policy(0, 0);

        assertThat(policy.timing(START.minusSeconds(1), START, END)).isEqualTo(Timing.TOO_EARLY);
        assertThat(policy.timing(START, START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(END, START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(END.plusSeconds(1), START, END)).isEqualTo(Timing.TOO_LATE);
    }

    @Test
    void widerWindowsFollowTheSettings() {
        CheckInPolicy policy = policy(180, 600);

        assertThat(policy.timing(START.minus(Duration.ofMinutes(170)), START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(END.plus(Duration.ofMinutes(590)), START, END)).isEqualTo(Timing.OPEN);
        assertThat(policy.timing(START.minus(Duration.ofMinutes(181)), START, END)).isEqualTo(Timing.TOO_EARLY);
        assertThat(policy.timing(END.plus(Duration.ofMinutes(601)), START, END)).isEqualTo(Timing.TOO_LATE);
    }

    @Test
    void theDefaultsAreOneHourBeforeAndTwoHoursAfter() {
        SchedulingProperties defaults = new SchedulingProperties();

        assertThat(defaults.getCheckInEarlyMinutes()).isEqualTo(60);
        assertThat(defaults.getCheckInLateMinutes()).isEqualTo(120);
    }
}