package com.careconnect.clinical.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class NoteAddendumTest {

    @Test
    void anAddendumKeepsItsOwners AndTrimmedText() {
        NoteAddendum a = NoteAddendum.create(1L, 2L, 3L, "  Culture result came back negative.\n");

        assertThat(a.getNoteId()).isEqualTo(1L);
        assertThat(a.getPatientId()).isEqualTo(2L);
        assertThat(a.getAuthorId()).isEqualTo(3L);
        assertThat(a.getBody()).isEqualTo("Culture result came back negative.");
    }

    @Test
    void aBlankOrMissingBodyIsRejected() {
        assertThatThrownBy(() -> NoteAddendum.create(1L, 2L, 3L, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NoteAddendum.create(1L, 2L, 3L, "   \n")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aBodyOfFiveThousandCharactersIsAcceptedAndOneMoreIsRejected() {
        assertThat(NoteAddendum.create(1L, 2L, 3L, "x".repeat(5000)).getBody()).hasSize(5000);

        assertThatThrownBy(() -> NoteAddendum.create(1L, 2L, 3L, "x".repeat(5001)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("5000");
    }

    @Test
    void aNulCharacterIsRejected() {
        assertThatThrownBy(() -> NoteAddendum.create(1L, 2L, 3L, "bad\u0000text"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("cannot be stored");
    }
}