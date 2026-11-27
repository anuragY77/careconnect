package com.careconnect.scheduling.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class ProviderAvailabilityTest {

    private static final Instant START = Instant.parse("2030-01-07T09:00:00Z");

    @Test
    void aNewWindowIsActiveAndCountsItsSlots() {
        ProviderAvailability a = ProviderAvailability.create(7L, START, START.plusSeconds(4 * 3600), 30, 3L);

        assertThat(a.getStatus()).isEqualTo(AvailabilityStatus.ACTIVE);
        assertThat(a.getProviderId()).isEqualTo(7L);
        assertThat(a.getCreatedBy()).isEqualTo(3L);
        assertThat(a.getSlotMinutes()).isEqualTo(30);
        assertThat(a.slotCount()).isEqualTo(8);
    }

    @Test
    void aWindowOfExactlyTwentyFourHoursIsAllowed() {
        ProviderAvailability a = ProviderAvailability.create(7L, START, START.plusSeconds(24 * 3600), 60, 3L);

        assertThat(a.slotCount()).isEqualTo(24);
    }

    @Test
    void nullTimesAreRejected() {
        assertThatThrownBy(() -> ProviderAvailability.create(7L, null, START, 30, 3L))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, null, 30, 3L))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEndThatIsNotAfterTheStartIsRejected() {
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, START, 30, 3L))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, START.minusSeconds(1800), 30, 3L))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSlotLengthOutsideTheRangeIsRejected() {
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, START.plusSeconds(3600), 4, 3L))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, START.plusSeconds(24 * 3600), 241, 3L))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aWindowLongerThanTwentyFourHoursIsRejected() {
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, START.plusSeconds(24 * 3600 + 60), 60, 3L))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aWindowThatIsNotAWholeNumberOfSlotsIsRejected() {
        assertThatThrownBy(() -> ProviderAvailability.create(7L, START, START.plusSeconds(100 * 60), 30, 3L))
            .isInstanceOf(IllegalArgumentException.class);
    }
}