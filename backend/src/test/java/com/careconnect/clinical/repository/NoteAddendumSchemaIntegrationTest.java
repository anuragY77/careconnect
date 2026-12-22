package com.careconnect.clinical.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.clinical.EncounterTestData;
import com.careconnect.clinical.EncounterTestData.Ids;
import com.careconnect.patient.service.PatientService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NoteAddendumSchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PatientService patients;

    private long noteId(Ids ids, boolean signed) {
        long noteId = jdbc.queryForObject("insert into clinical_note (encounter_id, patient_id, author_id, subjective) "
            + "values (?, ?, ?, 'Cough') returning note_id", Long.class, ids.encounterId(), ids.patientId(), ids.doctorId());
        if (signed) {
            jdbc.update("update clinical_note set status = 'SIGNED', signed_at = now(), signed_by = ? where note_id = ?",
                ids.doctorId(), noteId);
        }
        return noteId;
    }

    private void insert(long note, long patient, long author, String body) {
        jdbc.update("insert into note_addendum (note_id, patient_id, author_id, body) values (?, ?, ?, ?)",
            note, patient, author, body);
    }

    @Test
    void aSignedNoteTakesAnAddendumFromItsAuthor() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long note = noteId(ids, true);

        insert(note, ids.patientId(), ids.doctorId(), "Result arrived");

        assertThat(jdbc.queryForObject("select count(*) from note_addendum where note_id = ?", Integer.class, note))
            .isEqualTo(1);
    }

    @Test
    void aDraftNoteTakesNoAddendum() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long note = noteId(ids, false);

        assertThatThrownBy(() -> insert(note, ids.patientId(), ids.doctorId(), "Too early"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void onlyTheAuthorOfTheNoteMayAddToIt() {
        EncounterTestData data = new EncounterTestData(jdbc, patients);
        Ids ids = data.openEncounter();
        long note = noteId(ids, true);
        long other = data.newUser("DOCTOR");

        assertThatThrownBy(() -> insert(note, ids.patientId(), other, "Not mine"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void thePatientMustMatchTheNote() {
        EncounterTestData data = new EncounterTestData(jdbc, patients);
        Ids ids = data.openEncounter();
        long note = noteId(ids, true);
        long otherPatient = data.newPatient();

        assertThatThrownBy(() -> insert(note, otherPatient, ids.doctorId(), "Wrong chart"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aBlankOrTooLongBodyIsRejected() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long note = noteId(ids, true);

        assertThatThrownBy(() -> insert(note, ids.patientId(), ids.doctorId(), "   "))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(note, ids.patientId(), ids.doctorId(), "x".repeat(5001)))
            .isInstanceOf(DataIntegrityViolationException.class);
        insert(note, ids.patientId(), ids.doctorId(), "x".repeat(5000));
        assertThat(jdbc.queryForObject("select count(*) from note_addendum where note_id = ?", Integer.class, note))
            .isEqualTo(1);
    }

    @Test
    void anAddendumCanNeitherBeChangedNorDeleted() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long note = noteId(ids, true);
        insert(note, ids.patientId(), ids.doctorId(), "Original");

        assertThatThrownBy(() -> jdbc.update("update note_addendum set body = 'Changed' where note_id = ?", note))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("delete from note_addendum where note_id = ?", note))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select body from note_addendum where note_id = ?", String.class, note))
            .isEqualTo("Original");
    }
}