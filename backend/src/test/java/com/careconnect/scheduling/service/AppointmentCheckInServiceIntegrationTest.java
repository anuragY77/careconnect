package com.careconnect.scheduling.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.clinical.domain.EncounterStatus;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.patient.domain.Sex;
import com.careconnect.patient.service.NewPatient;
import com.careconnect.patient.service.PatientService;
import com.careconnect.scheduling.domain.AppointmentStatus;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties = "careconnect.scheduling.check-in-early-minutes=180")
@Import(TestcontainersConfiguration.class)
class AppointmentCheckInServiceIntegrationTest {

    private static final Instant HOUR = Instant.now().truncatedTo(ChronoUnit.HOURS);
    private static final Instant SOON = HOUR.plus(Duration.ofHours(2));
    private static final Instant FAR = Instant.now().plus(Duration.ofDays(80)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    @Autowired
    private AppointmentService service;

    @Autowired
    private AvailabilityService availability;

    @Autowired
    private SlotService slots;

    @Autowired
    private PatientService patients;

    @Autowired
    private JdbcTemplate jdbc;

    private long newUser(String role) {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role, status) "
            + "values (?, 'hash', 'Dr X', ?, ?, 'ACTIVE') returning user_id", Long.class, name, name + "@example.org", role);
    }

    private long newPatient() {
        String last = "Ci" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return patients.register(new NewPatient("Asha", last, LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null,
            null, null, null, null, null), false).patientId();
    }

    private long doctorWithWindowAt(long desk, Instant start) {
        long doctor = newUser("DOCTOR");
        availability.create(desk, doctor, start, start.plus(Duration.ofHours(2)), 60);
        return doctor;
    }

    private static void assertCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    private int encounters(long appointmentId) {
        return jdbc.queryForObject("select count(*) from encounter where appointment_id = ?", Integer.class, appointmentId);
    }

    @Test
    void checkingInMarksTheAppointmentAndOpensAnEncounter() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        long patient = newPatient();
        AppointmentView booked = service.book(desk, patient, doctor, SOON, null);

        CheckInResult result = service.checkIn(desk, booked.appointmentId(), booked.version());

        assertThat(result.appointment().status()).isEqualTo(AppointmentStatus.CHECKED_IN);
        assertThat(result.appointment().version()).isEqualTo(booked.version() + 1);
        assertThat(result.encounter().encounterId()).isPositive();
        assertThat(result.encounter().appointmentId()).isEqualTo(booked.appointmentId());
        assertThat(result.encounter().patientId()).isEqualTo(patient);
        assertThat(result.encounter().providerId()).isEqualTo(doctor);
        assertThat(result.encounter().openedBy()).isEqualTo(desk);
        assertThat(result.encounter().status()).isEqualTo(EncounterStatus.OPEN);
        assertThat(service.get(booked.appointmentId()).status()).isEqualTo(AppointmentStatus.CHECKED_IN);
        assertThat(encounters(booked.appointmentId())).isEqualTo(1);
    }

    @Test
    void checkingInIsAuditedForTheAppointmentAndTheEncounter() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        long patient = newPatient();
        AppointmentView booked = service.book(desk, patient, doctor, SOON, null);

        CheckInResult result = service.checkIn(desk, booked.appointmentId(), booked.version());

        Map<String, Object> checkedIn = jdbc.queryForMap("select outcome, patient_id, details ->> 'encounterId' as encounter, "
            + "details ->> 'providerId' as provider from audit_event where action = 'APPOINTMENT_CHECKED_IN' "
            + "and resource_id = ?", String.valueOf(booked.appointmentId()));
        assertThat(checkedIn).containsEntry("outcome", "SUCCESS").containsEntry("patient_id", patient)
            .containsEntry("encounter", String.valueOf(result.encounter().encounterId()))
            .containsEntry("provider", String.valueOf(doctor));
        assertThat(jdbc.queryForObject("select count(*) from audit_event where action = 'ENCOUNTER_OPENED' "
            + "and resource_id = ?", Integer.class, String.valueOf(result.encounter().encounterId()))).isEqualTo(1);
    }

    @Test
    void aCancelledAppointmentCannotCheckIn() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        AppointmentView booked = service.book(desk, newPatient(), doctor, SOON, null);
        AppointmentView cancelled = service.cancel(desk, booked.appointmentId(), booked.version(), "Changed mind");

        assertCode(catchThrowable(() -> service.checkIn(desk, booked.appointmentId(), cancelled.version())),
            ErrorCode.BUSINESS_RULE_VIOLATION);

        assertThat(service.get(booked.appointmentId()).status()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(encounters(booked.appointmentId())).isZero();
    }

    @Test
    void anAppointmentCannotCheckInTwice() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        AppointmentView booked = service.book(desk, newPatient(), doctor, SOON, null);
        CheckInResult first = service.checkIn(desk, booked.appointmentId(), booked.version());

        assertCode(catchThrowable(() -> service.checkIn(desk, booked.appointmentId(), first.appointment().version())),
            ErrorCode.BUSINESS_RULE_VIOLATION);

        assertThat(encounters(booked.appointmentId())).isEqualTo(1);
    }

    @Test
    void aStaleVersionIsAConflictAndChangesNothing() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        AppointmentView booked = service.book(desk, newPatient(), doctor, SOON, null);

        assertCode(catchThrowable(() -> service.checkIn(desk, booked.appointmentId(), booked.version() + 3)),
            ErrorCode.OPTIMISTIC_LOCK_CONFLICT);

        assertThat(service.get(booked.appointmentId()).status()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(encounters(booked.appointmentId())).isZero();
    }

    @Test
    void checkingInBeforeTheWindowOpensIsRefused() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, FAR);
        AppointmentView booked = service.book(desk, newPatient(), doctor, FAR, null);

        assertCode(catchThrowable(() -> service.checkIn(desk, booked.appointmentId(), booked.version())),
            ErrorCode.BUSINESS_RULE_VIOLATION);

        assertThat(service.get(booked.appointmentId()).status()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(encounters(booked.appointmentId())).isZero();
    }

    @Test
    void checkingInAfterTheWindowClosedIsRefused() {
        long desk = newUser("RECEPTIONIST");
        long doctor = newUser("DOCTOR");
        long patient = newPatient();
        long appointment = jdbc.queryForObject("insert into appointment (patient_id, provider_id, slot_start, slot_end, "
            + "status, booked_by) values (?, ?, ?::timestamptz, ?::timestamptz, 'BOOKED', ?) returning appointment_id",
            Long.class, patient, doctor, HOUR.minus(Duration.ofHours(5)).toString(),
            HOUR.minus(Duration.ofHours(4)).toString(), desk);

        assertCode(catchThrowable(() -> service.checkIn(desk, appointment, 0)), ErrorCode.BUSINESS_RULE_VIOLATION);

        assertThat(service.get(appointment).status()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(encounters(appointment)).isZero();
    }

    @Test
    void anInactivePatientCannotCheckIn() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        long patient = newPatient();
        AppointmentView booked = service.book(desk, patient, doctor, SOON, null);
        jdbc.update("update patient set status = 'INACTIVE' where patient_id = ?", patient);

        assertCode(catchThrowable(() -> service.checkIn(desk, booked.appointmentId(), booked.version())),
            ErrorCode.BUSINESS_RULE_VIOLATION);

        assertThat(encounters(booked.appointmentId())).isZero();
    }

    @Test
    void anUnknownAppointmentIsNotFound() {
        assertCode(catchThrowable(() -> service.checkIn(newUser("RECEPTIONIST"), 999_999_999L, 0)),
            ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void aCheckedInAppointmentCannotBeCancelledOrMovedAndKeepsItsSlot() {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        AppointmentView booked = service.book(desk, newPatient(), doctor, SOON, null);
        CheckInResult result = service.checkIn(desk, booked.appointmentId(), booked.version());
        long version = result.appointment().version();

        assertCode(catchThrowable(() -> service.cancel(desk, booked.appointmentId(), version, "Too late")),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), version,
            SOON.plus(Duration.ofHours(1)))), ErrorCode.BUSINESS_RULE_VIOLATION);
        assertThat(slots.list(doctor, HOUR, HOUR.plus(Duration.ofHours(6)))).extracting(SlotView::startTime)
            .doesNotContain(SOON);
    }

    @Test
    void simultaneousCheckInsLetExactlyOneWin() throws Exception {
        long desk = newUser("RECEPTIONIST");
        long doctor = doctorWithWindowAt(desk, SOON);
        AppointmentView booked = service.book(desk, newPatient(), doctor, SOON, null);
        int contenders = 5;

        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < contenders; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        service.checkIn(desk, booked.appointmentId(), booked.version());
                        return "CHECKED_IN";
                    } catch (ApiException e) {
                        return e.getErrorCode().name();
                    } catch (Exception e) {
                        return e.toString();
                    }
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            go.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<String> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(outcomes).filteredOn("CHECKED_IN"::equals).hasSize(1);
            assertThat(outcomes).filteredOn(o -> !o.equals("CHECKED_IN")).hasSize(contenders - 1)
                .containsOnly("OPTIMISTIC_LOCK_CONFLICT");
            assertThat(encounters(booked.appointmentId())).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}