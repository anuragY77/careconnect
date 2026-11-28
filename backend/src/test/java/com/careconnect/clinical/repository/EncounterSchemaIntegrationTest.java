package com.careconnect.clinical.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.patient.domain.Sex;
import com.careconnect.patient.service.NewPatient;
import com.careconnect.patient.service.PatientService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EncounterSchemaIntegrationTest {

    private record Visit(long appointmentId, long patientId, long doctorId) { }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PatientService patients;

    private long newPatient() {
        String last = "En" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return patients.register(new NewPatient("Asha", last, LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null,
            null, null, null, null, null), false).patientId();
    }

    private long newDoctor() {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role) "
            + "values (?, 'hash', 'Dr X', ?, 'DOCTOR') returning user_id", Long.class, name, name + "@example.org");
    }

    private Visit newVisit() {
        long patient = newPatient();
        long doctor = newDoctor();
        long appointment = jdbc.queryForObject("insert into appointment (patient_id, provider_id, slot_start, slot_end, "
            + "status, booked_by) values (?, ?, '2030-01-07T09:00:00Z', '2030-01-07T09:30:00Z', 'CHECKED_IN', ?) "
            + "returning appointment_id", Long.class, patient, doctor, doctor);
        return new Visit(appointment, patient, doctor);
    }

    private void insertEncounter(long appointment, long patient, long provider, long openedBy) {
        jdbc.update("insert into encounter (appointment_id, patient_id, provider_id, opened_by, opened_at) "
            + "values (?, ?, ?, ?, now())", appointment, patient, provider, openedBy);
    }

    private void insertEncounter(Visit v) {
        insertEncounter(v.appointmentId(), v.patientId(), v.doctorId(), v.doctorId());
    }

    @Test
    void anEncounterIsStoredOpenForAnAppointment() {
        Visit v = newVisit();

        insertEncounter(v);

        assertThat(jdbc.queryForObject("select status from encounter where appointment_id = ?", String.class,
            v.appointmentId())).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("select closed_at is null from encounter where appointment_id = ?", Boolean.class,
            v.appointmentId())).isTrue();
    }

    @Test
    void anAppointmentHasAtMostOneEncounter() {
        Visit v = newVisit();
        insertEncounter(v);

        assertThatThrownBy(() -> insertEncounter(v)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select count(*) from encounter where appointment_id = ?", Integer.class,
            v.appointmentId())).isEqualTo(1);
    }

    @Test
    void thePatientAndProviderMustMatchTheAppointment() {
        Visit v = newVisit();
        long otherPatient = newPatient();
        long otherDoctor = newDoctor();

        assertThatThrownBy(() -> insertEncounter(v.appointmentId(), otherPatient, v.doctorId(), v.doctorId()))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertEncounter(v.appointmentId(), v.patientId(), otherDoctor, v.doctorId()))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anUnknownAppointmentOrOpeningUserIsRejected() {
        Visit v = newVisit();

        assertThatThrownBy(() -> insertEncounter(999_999_999L, v.patientId(), v.doctorId(), v.doctorId()))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insertEncounter(v.appointmentId(), v.patientId(), v.doctorId(), 999_999_999L))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theStatusMustBeOpenOrClosed() {
        Visit v = newVisit();
        insertEncounter(v);

        assertThatThrownBy(() -> jdbc.update("update encounter set status = 'DONE' where appointment_id = ?",
            v.appointmentId())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aClosedEncounterNeedsAClosingTimeAndAnOpenOneCannotHaveOne() {
        Visit v = newVisit();
        insertEncounter(v);

        assertThatThrownBy(() -> jdbc.update("update encounter set status = 'CLOSED' where appointment_id = ?",
            v.appointmentId())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update encounter set closed_at = now() where appointment_id = ?",
            v.appointmentId())).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update("update encounter set status = 'CLOSED', closed_at = now() + interval '1 hour' where appointment_id = ?",
            v.appointmentId());
        assertThat(jdbc.queryForObject("select status from encounter where appointment_id = ?", String.class,
            v.appointmentId())).isEqualTo("CLOSED");
    }

    @Test
    void anEncounterCannotCloseBeforeItOpened() {
        Visit v = newVisit();
        insertEncounter(v);

        assertThatThrownBy(() -> jdbc.update("update encounter set status = 'CLOSED', "
            + "closed_at = opened_at - interval '1 minute' where appointment_id = ?", v.appointmentId()))
            .isInstanceOf(DataIntegrityViolationException.class);
    }
}