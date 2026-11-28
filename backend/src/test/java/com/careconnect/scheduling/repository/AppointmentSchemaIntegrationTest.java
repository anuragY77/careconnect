package com.careconnect.scheduling.repository;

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
class AppointmentSchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PatientService patients;

    private long newPatient() {
        String last = "Ap" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return patients.register(new NewPatient("Asha", last, LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null,
            null, null, null, null, null), false).patientId();
    }

    private long newDoctor() {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role) "
            + "values (?, 'hash', 'Dr X', ?, 'DOCTOR') returning user_id", Long.class, name, name + "@example.org");
    }

    private void insert(long patient, long provider, String start, String end, String status) {
        jdbc.update("insert into appointment (patient_id, provider_id, slot_start, slot_end, status, booked_by) "
            + "values (?, ?, ?::timestamptz, ?::timestamptz, ?, ?)", patient, provider, start, end, status, provider);
    }

    private void insertCancelled(long patient, long provider, String start, String end) {
        jdbc.update("insert into appointment (patient_id, provider_id, slot_start, slot_end, status, booked_by, "
            + "cancelled_reason, cancelled_at, cancelled_by) values (?, ?, ?::timestamptz, ?::timestamptz, 'CANCELLED', ?, "
            + "'Patient asked', now(), ?)", patient, provider, start, end, provider, provider);
    }

    private int count(long provider) {
        return jdbc.queryForObject("select count(*) from appointment where provider_id = ?", Integer.class, provider);
    }

    @Test
    void anOverlappingBookingForTheSameProviderIsRejected() {
        long doctor = newDoctor();
        long patient = newPatient();
        insert(patient, doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED");

        assertThatThrownBy(() -> insert(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(newPatient(), doctor, "2030-01-07T09:15:00Z", "2030-01-07T09:45:00Z", "BOOKED"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(count(doctor)).isEqualTo(1);
    }

    @Test
    void bookingsThatOnlyTouchAreAllowed() {
        long doctor = newDoctor();
        insert(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED");

        insert(newPatient(), doctor, "2030-01-07T09:30:00Z", "2030-01-07T10:00:00Z", "BOOKED");
        insert(newPatient(), doctor, "2030-01-07T08:30:00Z", "2030-01-07T09:00:00Z", "BOOKED");

        assertThat(count(doctor)).isEqualTo(3);
    }

    @Test
    void anotherProviderMayHaveTheSameTime() {
        long first = newDoctor();
        long second = newDoctor();
        insert(newPatient(), first, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED");

        insert(newPatient(), second, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED");

        assertThat(count(second)).isEqualTo(1);
    }

    @Test
    void cancelledAndNoShowRowsDoNotBlockTheSlot() {
        long doctor = newDoctor();
        insertCancelled(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z");
        insert(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "NO_SHOW");

        insert(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED");

        assertThat(count(doctor)).isEqualTo(3);
    }

    @Test
    void checkedInAndCompletedRowsStillHoldTheSlot() {
        long doctor = newDoctor();
        insert(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "CHECKED_IN");
        insert(newPatient(), doctor, "2030-01-07T10:00:00Z", "2030-01-07T10:30:00Z", "COMPLETED");

        assertThatThrownBy(() -> insert(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(newPatient(), doctor, "2030-01-07T10:00:00Z", "2030-01-07T10:30:00Z", "BOOKED"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anEndThatIsNotAfterTheStartAndAnUnknownStatusAreRejected() {
        long doctor = newDoctor();
        long patient = newPatient();

        assertThatThrownBy(() -> insert(patient, doctor, "2030-01-07T09:30:00Z", "2030-01-07T09:30:00Z", "BOOKED"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(patient, doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "DELETED"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anUnknownPatientIsRejected() {
        long doctor = newDoctor();

        assertThatThrownBy(() -> insert(999_999_999L, doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "BOOKED"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aCancelledRowNeedsAReasonATimeAndAnActor() {
        long doctor = newDoctor();
        long patient = newPatient();

        assertThatThrownBy(() -> insert(patient, doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z", "CANCELLED"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into appointment (patient_id, provider_id, slot_start, slot_end, status, "
            + "booked_by, cancelled_reason, cancelled_at, cancelled_by) values (?, ?, '2030-01-07T09:00:00Z', "
            + "'2030-01-07T09:30:00Z', 'CANCELLED', ?, '   ', now(), ?)", patient, doctor, doctor, doctor))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aRowThatIsNotCancelledCannotCarryCancellationData() {
        long doctor = newDoctor();
        long patient = newPatient();

        assertThatThrownBy(() -> jdbc.update("insert into appointment (patient_id, provider_id, slot_start, slot_end, status, "
            + "booked_by, cancelled_reason) values (?, ?, '2030-01-07T09:00:00Z', '2030-01-07T09:30:00Z', 'BOOKED', ?, 'x')",
            patient, doctor, doctor)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("insert into appointment (patient_id, provider_id, slot_start, slot_end, status, "
            + "booked_by, late_cancellation) values (?, ?, '2030-01-07T09:00:00Z', '2030-01-07T09:30:00Z', 'BOOKED', ?, true)",
            patient, doctor, doctor)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aLateCancellationFlagIsAllowedOnACancelledRow() {
        long doctor = newDoctor();
        insertCancelled(newPatient(), doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:30:00Z");

        jdbc.update("update appointment set late_cancellation = true where provider_id = ?", doctor);

        assertThat(jdbc.queryForObject("select late_cancellation from appointment where provider_id = ?", Boolean.class, doctor))
            .isTrue();
    }
}