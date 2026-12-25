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
class DiagnosisSchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PatientService patients;

    private long insert(long encounter, long patient, long user, String code, boolean primary) {
        return jdbc.queryForObject("insert into encounter_diagnosis (encounter_id, patient_id, icd10_code, description, "
            + "is_primary, recorded_by) values (?, ?, ?, 'Described', ?, ?) returning diagnosis_id", Long.class,
            encounter, patient, code, primary, user);
    }

    private long insert(Ids ids, String code, boolean primary) {
        return insert(ids.encounterId(), ids.patientId(), ids.doctorId(), code, primary);
    }

    private void remove(long diagnosis, long user) {
        jdbc.update("update encounter_diagnosis set status = 'REMOVED', removed_by = ?, removed_at = now() + interval '1 second' "
            + "where diagnosis_id = ?", user, diagnosis);
    }

    @Test
    void aDiagnosisIsStoredAgainstAnEncounter() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();

        long id = insert(ids, "I10", true);

        assertThat(jdbc.queryForObject("select status from encounter_diagnosis where diagnosis_id = ?", String.class, id))
            .isEqualTo("ACTIVE");
    }

    @Test
    void theCodeMustExistAndThePatientMustMatchTheEncounter() {
        EncounterTestData data = new EncounterTestData(jdbc, patients);
        Ids ids = data.openEncounter();
        long otherPatient = data.newPatient();

        assertThatThrownBy(() -> insert(ids, "Z99.99", false)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(ids.encounterId(), otherPatient, ids.doctorId(), "I10", false))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anActiveCodeCanBeRecordedOnlyOncePerEncounter() {
        EncounterTestData data = new EncounterTestData(jdbc, patients);
        Ids ids = data.openEncounter();
        Ids other = data.openEncounter();
        insert(ids, "I10", false);

        assertThatThrownBy(() -> insert(ids, "I10", false)).isInstanceOf(DataIntegrityViolationException.class);
        insert(other, "I10", false);
    }

    @Test
    void anEncounterHasAtMostOneActivePrimaryDiagnosis() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        insert(ids, "I10", true);

        assertThatThrownBy(() -> insert(ids, "E11.9", true)).isInstanceOf(DataIntegrityViolationException.class);
        insert(ids, "E11.9", false);
        insert(ids, "J06.9", false);
    }

    @Test
    void aRemovedDiagnosisFreesItsCodeAndItsPrimarySlot() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long first = insert(ids, "I10", true);

        remove(first, ids.doctorId());
        long again = insert(ids, "I10", true);

        assertThat(again).isNotEqualTo(first);
        assertThat(jdbc.queryForObject("select count(*) from encounter_diagnosis where encounter_id = ?", Integer.class,
            ids.encounterId())).isEqualTo(2);
    }

    @Test
    void removingNeedsWhoAndWhen() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long id = insert(ids, "I10", false);

        assertThatThrownBy(() -> jdbc.update("update encounter_diagnosis set status = 'REMOVED' where diagnosis_id = ?", id))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update encounter_diagnosis set removed_by = ? where diagnosis_id = ?",
            ids.doctorId(), id)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void onlyTheStatusOfAnActiveDiagnosisCanChange() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long id = insert(ids, "I10", true);

        assertThatThrownBy(() -> jdbc.update("update encounter_diagnosis set icd10_code = 'E11.9' where diagnosis_id = ?", id))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update encounter_diagnosis set is_primary = false where diagnosis_id = ?", id))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update encounter_diagnosis set description = 'Changed' where diagnosis_id = ?", id))
            .isInstanceOf(DataIntegrityViolationException.class);
        remove(id, ids.doctorId());
        assertThat(jdbc.queryForObject("select icd10_code from encounter_diagnosis where diagnosis_id = ?", String.class, id))
            .isEqualTo("I10");
    }

    @Test
    void aRemovedDiagnosisStaysRemovedAndNothingIsDeleted() {
        Ids ids = new EncounterTestData(jdbc, patients).openEncounter();
        long id = insert(ids, "I10", false);
        remove(id, ids.doctorId());

        assertThatThrownBy(() -> jdbc.update("update encounter_diagnosis set status = 'ACTIVE', removed_by = null, "
            + "removed_at = null where diagnosis_id = ?", id)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("delete from encounter_diagnosis where diagnosis_id = ?", id))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select status from encounter_diagnosis where diagnosis_id = ?", String.class, id))
            .isEqualTo("REMOVED");
    }
}