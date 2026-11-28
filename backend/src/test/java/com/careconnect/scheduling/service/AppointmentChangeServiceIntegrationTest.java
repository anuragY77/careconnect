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
class AppointmentChangeServiceIntegrationTest {

    private static final Instant BASE = Instant.now().plus(Duration.ofDays(70)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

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
        String last = "Ch" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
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

    @Test
    void cancellingFreesTheSlotAndRecordsTheDetails() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(2), null);
        long canceller = newDesk();

        AppointmentView cancelled = service.cancel(canceller, booked.appointmentId(), booked.version(), "  Patient unwell ");

        assertThat(cancelled.status()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(cancelled.cancelledReason()).isEqualTo("Patient unwell");
        assertThat(cancelled.cancelledAt()).isNotNull();
        assertThat(cancelled.lateCancellation()).isFalse();
        assertThat(cancelled.version()).isEqualTo(booked.version() + 1);
        assertThat(jdbc.queryForObject("select cancelled_by from appointment where appointment_id = ?", Long.class,
            booked.appointmentId())).isEqualTo(canceller);
        assertThat(slots.list(doctor, at(-1), at(6))).extracting(SlotView::startTime).contains(slot(2));
    }

    @Test
    void cancellingFarAheadIsNotFlaggedButCancellingInsideTheWindowIs() {
        long desk = newDesk();
        long doctor = newUser("DOCTOR", "ACTIVE");
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        availability.create(desk, doctor, hour.plus(Duration.ofHours(2)), hour.plus(Duration.ofHours(4)), 60);
        availability.create(desk, doctor, at(0), at(2), 60);
        AppointmentView near = service.book(desk, newPatient(), doctor, hour.plus(Duration.ofHours(2)), null);
        AppointmentView far = service.book(desk, newPatient(), doctor, at(0), null);

        AppointmentView lateOne = service.cancel(desk, near.appointmentId(), near.version(), "Changed mind");
        AppointmentView earlyOne = service.cancel(desk, far.appointmentId(), far.version(), "Changed mind");

        assertThat(lateOne.lateCancellation()).isTrue();
        assertThat(earlyOne.lateCancellation()).isFalse();
    }

    @Test
    void cancellingIsAuditedWithTheLateFlagButNotTheReason() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long patient = newPatient();
        AppointmentView booked = service.book(desk, patient, doctor, slot(1), null);

        service.cancel(desk, booked.appointmentId(), booked.version(), "Zzz-Secret-Reason");

        Map<String, Object> event = jdbc.queryForMap("select outcome, resource_type, patient_id, "
            + "details ->> 'lateCancellation' as late, details::text as details from audit_event "
            + "where action = 'APPOINTMENT_CANCELLED' and resource_id = ?", String.valueOf(booked.appointmentId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("resource_type", "APPOINTMENT")
            .containsEntry("patient_id", patient).containsEntry("late", "false");
        assertThat((String) event.get("details")).doesNotContain("Secret");
    }

    @Test
    void anAppointmentCannotBeCancelledTwiceOrAfterCheckIn() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView first = service.book(desk, newPatient(), doctor, slot(0), null);
        AppointmentView second = service.book(desk, newPatient(), doctor, slot(1), null);
        AppointmentView done = service.cancel(desk, first.appointmentId(), first.version(), "Changed mind");
        jdbc.update("update appointment set status = 'CHECKED_IN' where appointment_id = ?", second.appointmentId());
        long checkedInVersion = jdbc.queryForObject("select version from appointment where appointment_id = ?", Long.class,
            second.appointmentId());

        assertCode(catchThrowable(() -> service.cancel(desk, first.appointmentId(), done.version(), "Again")),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.cancel(desk, second.appointmentId(), checkedInVersion, "Late")),
            ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void cancellingNeedsAReasonAndTheCurrentVersion() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(0), null);

        assertCode(catchThrowable(() -> service.cancel(desk, booked.appointmentId(), booked.version(), null)),
            ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.cancel(desk, booked.appointmentId(), booked.version(), "   ")),
            ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.cancel(desk, booked.appointmentId(), booked.version(), "x".repeat(256))),
            ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.cancel(desk, booked.appointmentId(), booked.version() + 5, "Reason")),
            ErrorCode.OPTIMISTIC_LOCK_CONFLICT);
        assertThat(service.get(booked.appointmentId()).status()).isEqualTo(AppointmentStatus.BOOKED);
    }

    @Test
    void cancellingAnUnknownAppointmentIsNotFound() {
        assertCode(catchThrowable(() -> service.cancel(newDesk(), 999_999_999L, 0, "Reason")), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void reschedulingMovesTheSameAppointmentToAFreeSlot() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(1), "Check");

        AppointmentView moved = service.reschedule(desk, booked.appointmentId(), booked.version(), slot(5));

        assertThat(moved.appointmentId()).isEqualTo(booked.appointmentId());
        assertThat(moved.slotStart()).isEqualTo(slot(5));
        assertThat(moved.slotEnd()).isEqualTo(slot(6));
        assertThat(moved.status()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(moved.reason()).isEqualTo("Check");
        assertThat(moved.version()).isEqualTo(booked.version() + 1);
        List<Instant> offered = slots.list(doctor, at(-1), at(6)).stream().map(SlotView::startTime).toList();
        assertThat(offered).contains(slot(1)).doesNotContain(slot(5));
    }

    @Test
    void reschedulingIsAuditedWithTheSlotBeforeAndAfter() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        long patient = newPatient();
        AppointmentView booked = service.book(desk, patient, doctor, slot(1), null);

        service.reschedule(desk, booked.appointmentId(), booked.version(), slot(4));

        Map<String, Object> event = jdbc.queryForMap("select outcome, patient_id, details ->> 'slotStartBefore' as before, "
            + "details ->> 'slotStartAfter' as after from audit_event where action = 'APPOINTMENT_RESCHEDULED' "
            + "and resource_id = ?", String.valueOf(booked.appointmentId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("patient_id", patient)
            .containsEntry("before", slot(1).toString()).containsEntry("after", slot(4).toString());
    }

    @Test
    void reschedulingOntoABookedSlotIsRefusedAndLeavesTheAppointmentWhereItWas() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView mine = service.book(desk, newPatient(), doctor, slot(1), null);
        service.book(desk, newPatient(), doctor, slot(3), null);

        assertCode(catchThrowable(() -> service.reschedule(desk, mine.appointmentId(), mine.version(), slot(3))),
            ErrorCode.SLOT_TAKEN);

        AppointmentView after = service.get(mine.appointmentId());
        assertThat(after.slotStart()).isEqualTo(slot(1));
        assertThat(after.version()).isEqualTo(mine.version());
    }

    @Test
    void reschedulingToTheSameSlotOrANonSlotOrThePastIsRefused() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(1), null);

        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), booked.version(), slot(1))),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), booked.version(),
            slot(2).plus(Duration.ofMinutes(10)))), ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), booked.version(), at(10))),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), booked.version(),
            Instant.now().minus(Duration.ofDays(1)))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), booked.version(), null)),
            ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void reschedulingNeedsTheCurrentVersionAndABookedAppointment() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(1), null);

        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), booked.version() + 3, slot(2))),
            ErrorCode.OPTIMISTIC_LOCK_CONFLICT);
        AppointmentView cancelled = service.cancel(desk, booked.appointmentId(), booked.version(), "Changed mind");
        assertCode(catchThrowable(() -> service.reschedule(desk, booked.appointmentId(), cancelled.version(), slot(2))),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.reschedule(desk, 999_999_999L, 0, slot(2))), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void aRescheduledAppointmentCanStillBeCancelledWithTheNewVersion() {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        AppointmentView booked = service.book(desk, newPatient(), doctor, slot(1), null);
        AppointmentView moved = service.reschedule(desk, booked.appointmentId(), booked.version(), slot(4));

        assertCode(catchThrowable(() -> service.cancel(desk, booked.appointmentId(), booked.version(), "Stale")),
            ErrorCode.OPTIMISTIC_LOCK_CONFLICT);
        assertThat(service.cancel(desk, booked.appointmentId(), moved.version(), "Changed mind").status())
            .isEqualTo(AppointmentStatus.CANCELLED);
    }

    @Test
    void simultaneousReschedulesOntoOneFreeSlotLetExactlyOneWin() throws Exception {
        long desk = newDesk();
        long doctor = newDoctorWithWindow(desk);
        int contenders = 5;
        List<AppointmentView> mine = new ArrayList<>();
        for (int i = 0; i < contenders; i++) {
            mine.add(service.book(desk, newPatient(), doctor, slot(i), null));
        }

        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (AppointmentView view : mine) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        service.reschedule(desk, view.appointmentId(), view.version(), slot(7));
                        return "MOVED";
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

            assertThat(outcomes).filteredOn("MOVED"::equals).hasSize(1);
            assertThat(outcomes).filteredOn(o -> !o.equals("MOVED")).hasSize(contenders - 1).containsOnly("SLOT_TAKEN");
            assertThat(jdbc.queryForObject("select count(*) from appointment where provider_id = ? and slot_start = ?::timestamptz",
                Integer.class, doctor, slot(7).toString())).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}