package com.careconnect.clinical.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.clinical.domain.EncounterStatus;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.patient.domain.Sex;
import com.careconnect.patient.service.NewPatient;
import com.careconnect.patient.service.PatientService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EncounterServiceIntegrationTest {

    private record Visit(long appointmentId, long patientId, long doctorId) { }

    @Autowired
    private EncounterService service;

    @Autowired
    private PatientService patients;

    @Autowired
    private JdbcTemplate jdbc;

    private Visit newVisit() {
        String last = "Es" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        long patient = patients.register(new NewPatient("Asha", last, LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null,
            null, null, null, null, null), false).patientId();
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long doctor = jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role) "
            + "values (?, 'hash', 'Dr X', ?, 'DOCTOR') returning user_id", Long.class, name, name + "@example.org");
        long appointment = jdbc.queryForObject("insert into appointment (patient_id, provider_id, slot_start, slot_end, "
            + "status, booked_by) values (?, ?, '2030-01-07T09:00:00Z', '2030-01-07T09:30:00Z', 'CHECKED_IN', ?) "
            + "returning appointment_id", Long.class, patient, doctor, doctor);
        return new Visit(appointment, patient, doctor);
    }

    @Test
    void opensAnOpenEncounterForTheAppointment() {
        Visit v = newVisit();

        EncounterView view = service.open(v.doctorId(), v.appointmentId(), v.patientId(), v.doctorId());

        assertThat(view.encounterId()).isPositive();
        assertThat(view.appointmentId()).isEqualTo(v.appointmentId());
        assertThat(view.patientId()).isEqualTo(v.patientId());
        assertThat(view.providerId()).isEqualTo(v.doctorId());
        assertThat(view.status()).isEqualTo(EncounterStatus.OPEN);
        assertThat(view.openedBy()).isEqualTo(v.doctorId());
        assertThat(view.openedAt()).isNotNull();
        assertThat(view.closedAt()).isNull();
        assertThat(view.version()).isZero();
    }

    @Test
    void openingIsAuditedWithIdentifiersOnly() {
        Visit v = newVisit();

        EncounterView view = service.open(v.doctorId(), v.appointmentId(), v.patientId(), v.doctorId());

        Map<String, Object> event = jdbc.queryForMap("select outcome, resource_type, patient_id, "
            + "details ->> 'appointmentId' as appointment, details ->> 'providerId' as provider "
            + "from audit_event where action = 'ENCOUNTER_OPENED' and resource_id = ?", String.valueOf(view.encounterId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("resource_type", "ENCOUNTER")
            .containsEntry("patient_id", v.patientId()).containsEntry("appointment", String.valueOf(v.appointmentId()))
            .containsEntry("provider", String.valueOf(v.doctorId()));
    }

    @Test
    void aSecondEncounterForTheSameAppointmentIsAConflict() {
        Visit v = newVisit();
        service.open(v.doctorId(), v.appointmentId(), v.patientId(), v.doctorId());

        Throwable thrown = catchThrowable(() -> service.open(v.doctorId(), v.appointmentId(), v.patientId(), v.doctorId()));

        assertThat(thrown).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.CONFLICT));
        assertThat(jdbc.queryForObject("select count(*) from encounter where appointment_id = ?", Integer.class,
            v.appointmentId())).isEqualTo(1);
    }

    @Test
    void anEncounterReadsBackAndAnUnknownOneIsNotFound() {
        Visit v = newVisit();
        EncounterView opened = service.open(v.doctorId(), v.appointmentId(), v.patientId(), v.doctorId());

        assertThat(service.get(opened.encounterId())).isEqualTo(opened);
        assertThat(catchThrowable(() -> service.get(999_999_999L))).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.RESOURCE_NOT_FOUND));
    }
}