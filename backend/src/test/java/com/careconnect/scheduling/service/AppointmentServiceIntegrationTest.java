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
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.careconnect.TestcontainersConfiguration;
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

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AppointmentServiceIntegrationTest {

    private static final Instant BASE = Instant.now().plus(Duration.ofDays(60)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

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

    private long newUser(String role, String status) {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role, status) "
            + "values (?, 'hash', 'Dr X', ?, ?, ?) returning user_id", Long.class, name, name + "@example.org", role, status);
    }

    private long newDesk() {
        return newUser("RECEPTIONIST", "ACTIVE");
    }

    private long newDoctorWithWindow(long desk) {
        long doctor = newUser("DOCTOR", "ACTIVE");
        availability.create(desk, doctor, at(0), at(4), 30);
        return doctor;
    }

    private long newPatient() {
        String last = "Bk" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        return patients.register(new NewPatient("Asha", last, LocalDate.of(1990, 1, 1), Sex.FEMALE, null, null,
            null, null, null, null, null), false).patientId();
    }

    private static Instant at(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    private static Instant slot(int index) {
        return BASE.plus(Duration.ofMinutes(30L * index));
    }

    private static void assertCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    private int holding(long doctor) {
        return jdbc.queryForObject("select count(*) from appointment where provider_id = ? "
            + "and status not in ('CANCELLED', 'NO_SHOW')", Integer.class, doctor);
    }

    @Test
    void booksAFreeSlotForAPatient() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long patient = newPatient();

        AppointmentView view = service.book(desk, patient, doctor, slot(2), "  Follow-up  ");

        assertThat(view.appointmentId()).isPositive();
        assertThat(view.patientId()).isEqualTo(patient);
        assertThat(view.providerId()).isEqualTo(doctor);
        assertThat(view.slotStart()).isEqualTo(slot(2));
        assertThat(view.slotEnd()).isEqualTo(slot(3));
        assertThat(view.reason()).isEqualTo("Follow-up");
        assertThat(view.status()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(view.bookedBy()).isEqualTo(desk);
        assertThat(view.version()).isZero();
        assertThat(jdbc.queryForObject("select status from appointment where appointment_id = ?", String.class,
            view.appointmentId())).isEqualTo("BOOKED");
    }

    @Test
    void aBlankReasonIsStoredAsNull() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);

        assertThat(service.book(desk, newPatient(), doctor, slot(0), "   ").reason()).isNull();
        assertThat(service.book(desk, newPatient(), doctor, slot(1), null).reason()).isNull();
    }

    @Test
    void bookingIsAuditedWithoutTheReason() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long patient = newPatient();

        AppointmentView view = service.book(desk, patient, doctor, slot(0), "Zzz-Secret-Reason");

        Map<String, Object> event = jdbc.queryForMap("select outcome, resource_type, patient_id, "
            + "details ->> 'providerId' as provider, details::text as details from audit_event "
            + "where action = 'APPOINTMENT_BOOKED' and resource_id = ?", String.valueOf(view.appointmentId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("resource_type", "APPOINTMENT")
            .containsEntry("patient_id", patient).containsEntry("provider", String.valueOf(doctor));
        assertThat((String) event.get("details")).doesNotContain("Secret");
    }

    @Test
    void aBookedSlotIsNoLongerOffered() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        assertThat(slots.list(doctor, at(-1), at(6))).hasSize(8);

        service.book(desk, newPatient(), doctor, slot(2), null);

        List<SlotView> offered = slots.list(doctor, at(-1), at(6));
        assertThat(offered).hasSize(7);
        assertThat(offered).extracting(SlotView::startTime).doesNotContain(slot(2));
    }

    @Test
    void theSameSlotCannotBeBookedTwice() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        service.book(desk, newPatient(), doctor, slot(1), null);

        assertCode(catchThrowable(() -> service.book(desk, newPatient(), doctor, slot(1), null)), ErrorCode.SLOT_TAKEN);

        assertThat(holding(doctor)).isEqualTo(1);
    }

    @Test
    void aRefusedBookingLeavesNoAuditEntry() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        service.book(desk, newPatient(), doctor, slot(1), null);

        catchThrowable(() -> service.book(desk, newPatient(), doctor, slot(1), null));

        assertThat(jdbc.queryForObject("select count(*) from audit_event where action = 'APPOINTMENT_BOOKED' "
            + "and details ->> 'providerId' = ?", Integer.class, String.valueOf(doctor))).isEqualTo(1);
    }

    @Test
    void aNeighbouringSlotCanStillBeBooked() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        service.book(desk, newPatient(), doctor, slot(1), null);

        assertThat(service.book(desk, newPatient(), doctor, slot(2), null).appointmentId()).isPositive();
        assertThat(service.book(desk, newPatient(), doctor, slot(0), null).appointmentId()).isPositive();
    }

    @Test
    void aCancelledSlotIsOfferedAndBookableAgain() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView first = service.book(desk, newPatient(), doctor, slot(1), null);
        jdbc.update("update appointment set status = 'CANCELLED' where appointment_id = ?", first.appointmentId());

        assertThat(slots.list(doctor, at(-1), at(6))).extracting(SlotView::startTime).contains(slot(1));
        assertThat(service.book(desk, newPatient(), doctor, slot(1), null).appointmentId()).isNotEqualTo(first.appointmentId());
    }

    @Test
    void aTimeThatIsNotAnOfferedSlotIsRefused() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long patient = newPatient();

        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, at(0).plus(Duration.ofMinutes(10)), null)),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, at(0).plusMillis(500), null)),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, at(4), null)), ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, at(10), null)), ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, at(-1), null)), ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void aSlotThatAlreadyStartedIsRefused() {
        long desk = newDesk();
        long doctor = newUser("DOCTOR", "ACTIVE");
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        jdbc.update("insert into provider_availability (provider_id, start_time, end_time, slot_minutes, status, created_by) "
            + "values (?, ?::timestamptz, ?::timestamptz, 60, 'ACTIVE', ?)", doctor, hour.minus(Duration.ofHours(2)).toString(),
            hour.plus(Duration.ofHours(2)).toString(), desk);
        long patient = newPatient();

        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, hour.minus(Duration.ofHours(1)), null)),
            ErrorCode.VALIDATION_FAILED);
        assertThat(service.book(desk, patient, doctor, hour.plus(Duration.ofHours(1)), null).appointmentId()).isPositive();
    }

    @Test
    void anUnknownOrInactivePatientCannotBeBooked() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long inactive = newPatient();
        jdbc.update("update patient set status = 'INACTIVE' where patient_id = ?", inactive);

        assertCode(catchThrowable(() -> service.book(desk, 999_999_999L, doctor, slot(0), null)), ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(catchThrowable(() -> service.book(desk, inactive, doctor, slot(0), null)), ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void anUnknownInactiveOrNonDoctorProviderIsNotFound() {
        long desk = newDesk();
        long patient = newPatient();
        long nurse = newUser("NURSE", "ACTIVE");
        long gone = newUser("DOCTOR", "INACTIVE");

        assertCode(catchThrowable(() -> service.book(desk, patient, 999_999_999L, slot(0), null)), ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(catchThrowable(() -> service.book(desk, patient, nurse, slot(0), null)), ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(catchThrowable(() -> service.book(desk, patient, gone, slot(0), null)), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void aMissingSlotStartAndATooLongReasonAreRefused() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long patient = newPatient();

        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, null, null)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.book(desk, patient, doctor, slot(0), "x".repeat(256))),
            ErrorCode.VALIDATION_FAILED);
        assertThat(service.book(desk, patient, doctor, slot(0), "x".repeat(255)).reason()).hasSize(255);
    }

    @Test
    void anAppointmentCanBeReadBackAndAnUnknownOneIsNotFound() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(3), "Check");

        assertThat(service.get(booked.appointmentId())).isEqualTo(booked);
        assertCode(catchThrowable(() -> service.get(999_999_999L)), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void simultaneousBookingsOfOneSlotLetExactlyOneWin() throws Exception {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        int contenders = 8;
        List<Long> contenderPatients = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            contenderPatients.add(newPatient());
        }

        List<String> outcomes = race(contenders, index ->
            () -> service.book(desk, contenderPatients.get(index), doctor, slot(2), null));

        assertThat(outcomes).filteredOn("BOOKED"::equals).hasSize(1);
        assertThat(outcomes).filteredOn(o -> !o.equals("BOOKED")).hasSize(contenders - 1).containsOnly("SLOT_TAKEN");
        assertThat(holding(doctor)).isEqualTo(1);
    }

    @Test
    void simultaneousBookingsOfTwoSlotsLetOneWinPerSlot() throws Exception {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        int contenders = 6;
        List<Long> contenderPatients = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            contenderPatients.add(newPatient());
        }

        List<String> outcomes = race(contenders, index ->
            () -> service.book(desk, contenderPatients.get(index), doctor, slot(index % 2), null));

        assertThat(outcomes).filteredOn("BOOKED"::equals).hasSize(2);
        assertThat(outcomes).filteredOn(o -> !o.equals("BOOKED")).containsOnly("SLOT_TAKEN");
        assertThat(holding(doctor)).isEqualTo(2);
    }

    private interface Attempt {
        Callable<Object> forContender(int index);
    }

    private List<String> race(int contenders, Attempt attempt) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < contenders; i++) {
                Callable<Object> body = attempt.forContender(i);
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        body.call();
                        return "BOOKED";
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
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }
}
