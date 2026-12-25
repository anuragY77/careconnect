package com.careconnect.clinical.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class DiagnosisTest {

    private static Diagnosis diagnosis() {
        return Diagnosis.record(1L, 2L, "I10", "Essential (primary) hypertension", true, 3L);
    }

    @Test
    void aNewDiagnosisIsActiveAndKeepsItsDetails() {
        Diagnosis d = diagnosis();

        assertThat(d.getEncounterId()).isEqualTo(1L);
        assertThat(d.getPatientId()).isEqualTo(2L);
        assertThat(d.getIcd10Code()).isEqualTo("I10");
        assertThat(d.getDescription()).isEqualTo("Essential (primary) hypertension");
        assertThat(d.isPrimaryDiagnosis()).isTrue();
        assertThat(d.getStatus()).isEqualTo(DiagnosisStatus.ACTIVE);
        assertThat(d.getRecordedBy()).isEqualTo(3L);
        assertThat(d.getRemovedBy()).isNull();
        assertThat(d.getRemovedAt()).isNull();
    }

    @Test
    void aCodeAndDescriptionAreRequired() {
        assertThatThrownBy(() -> Diagnosis.record(1L, 2L, null, "x", false, 3L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Diagnosis.record(1L, 2L, " ", "x", false, 3L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Diagnosis.record(1L, 2L, "I10", null, false, 3L)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Diagnosis.record(1L, 2L, "I10", "  ", false, 3L)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void removingMarksItRemovedWithWhoAndWhen() {
        Diagnosis d = diagnosis();
        Instant at = Instant.parse("2030-01-07T09:15:00Z");

        d.remove(4L, at);

        assertThat(d.getStatus()).isEqualTo(DiagnosisStatus.REMOVED);
        assertThat(d.getRemovedBy()).isEqualTo(4L);
        assertThat(d.getRemovedAt()).isEqualTo(at);
        assertThat(d.getIcd10Code()).isEqualTo("I10");
    }

    @Test
    void aRemovedDiagnosisCannotBeRemovedAgain() {
        Diagnosis d = diagnosis();
        d.remove(4L, Instant.now());

        assertThatThrownBy(() -> d.remove(4L, Instant.now())).isInstanceOf(IllegalStateException.class);
    }
}