package com.careconnect.clinical.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class EncounterTest {

    private static final Instant AT = Instant.parse("2030-01-07T09:00:00Z");

    @Test
    void anEncounterIsOpenedWithTheGivenIds() {
        Encounter e = Encounter.open(11L, 5L, 7L, 3L, AT);

        assertThat(e.getAppointmentId()).isEqualTo(11L);
        assertThat(e.getPatientId()).isEqualTo(5L);
        assertThat(e.getProviderId()).isEqualTo(7L);
        assertThat(e.getOpenedBy()).isEqualTo(3L);
        assertThat(e.getOpenedAt()).isEqualTo(AT);
        assertThat(e.getStatus()).isEqualTo(EncounterStatus.OPEN);
    }

    @Test
    void aNewEncounterHasNoClosingTime() {
        assertThat(Encounter.open(11L, 5L, 7L, 3L, AT).getClosedAt()).isNull();
    }

    @Test
    void anOpeningTimeIsRequired() {
        assertThatThrownBy(() -> Encounter.open(11L, 5L, 7L, 3L, null)).isInstanceOf(IllegalArgumentException.class);
    }
}