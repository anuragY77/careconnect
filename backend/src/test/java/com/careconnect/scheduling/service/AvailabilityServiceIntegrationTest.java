package com.careconnect.scheduling.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.scheduling.domain.AvailabilityStatus;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AvailabilityServiceIntegrationTest {

    private static final Instant BASE = Instant.now().plus(Duration.ofDays(40)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    @Autowired
    private AvailabilityService service;

    @Autowired
    private JdbcTemplate jdbc;

    private long newUser(String role, String status) {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role, status) "
            + "values (?, 'hash', 'Dr X', ?, ?, ?) returning user_id", Long.class, name, name + "@example.org", role, status);
    }

    private long newDoctor() {
        return newUser("DOCTOR", "ACTIVE");
    }

    private long newReceptionist() {
        return newUser("RECEPTIONIST", "ACTIVE");
    }

    private static Instant at(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    private static void assertCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    @Test
    void createsAnActiveWindowRecordedByTheActingUser() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        AvailabilityView view = service.create(desk, doctor, at(0), at(4), 30);

        assertThat(view.availabilityId()).isPositive();
        assertThat(view.providerId()).isEqualTo(doctor);
        assertThat(view.startTime()).isEqualTo(at(0));
        assertThat(view.endTime()).isEqualTo(at(4));
        assertThat(view.slotMinutes()).isEqualTo(30);
        assertThat(view.slotCount()).isEqualTo(8);
        assertThat(view.status()).isEqualTo(AvailabilityStatus.ACTIVE);
        assertThat(jdbc.queryForObject("select created_by from provider_availability where availability_id = ?", Long.class,
            view.availabilityId())).isEqualTo(desk);
    }

    @Test
    void creatingIsAudited() {
        long doctor = newDoctor();

        AvailabilityView view = service.create(newReceptionist(), doctor, at(0), at(2), 15);

        Map<String, Object> event = jdbc.queryForMap("select outcome, resource_type, resource_id, "
            + "details ->> 'providerId' as provider, details ->> 'slotMinutes' as slot from audit_event "
            + "where action = 'AVAILABILITY_CREATED' and resource_id = ?", String.valueOf(view.availabilityId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("resource_type", "AVAILABILITY")
            .containsEntry("provider", String.valueOf(doctor)).containsEntry("slot", "15");
    }

    @Test
    void anOverlappingWindowForTheSameProviderIsAConflict() {
        long doctor = newDoctor();
        long desk = newReceptionist();
        service.create(desk, doctor, at(0), at(4), 30);

        assertCode(catchThrowable(() -> service.create(desk, doctor, at(2), at(6), 30)), ErrorCode.CONFLICT);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(1), at(2), 30)), ErrorCode.CONFLICT);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(4), 30)), ErrorCode.CONFLICT);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(-1), at(8), 60)), ErrorCode.CONFLICT);
    }

    @Test
    void aWindowThatOnlyTouchesIsAccepted() {
        long doctor = newDoctor();
        long desk = newReceptionist();
        service.create(desk, doctor, at(2), at(4), 30);

        assertThat(service.create(desk, doctor, at(4), at(6), 30).availabilityId()).isPositive();
        assertThat(service.create(desk, doctor, at(0), at(2), 30).availabilityId()).isPositive();
    }

    @Test
    void anotherProviderCanUseTheSameTime() {
        long desk = newReceptionist();
        service.create(desk, newDoctor(), at(0), at(4), 30);

        assertThat(service.create(desk, newDoctor(), at(0), at(4), 30).availabilityId()).isPositive();
    }

    @Test
    void aConflictLeavesNoAuditEntryAndNoRow() {
        long doctor = newDoctor();
        long desk = newReceptionist();
        service.create(desk, doctor, at(0), at(4), 30);

        service.create(desk, doctor, at(10), at(12), 30);
        catchThrowable(() -> service.create(desk, doctor, at(11), at(13), 30));

        assertThat(jdbc.queryForObject("select count(*) from provider_availability where provider_id = ?", Integer.class,
            doctor)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from audit_event where action = 'AVAILABILITY_CREATED' "
            + "and details ->> 'providerId' = ?", Integer.class, String.valueOf(doctor))).isEqualTo(2);
    }

    @Test
    void missingValuesAreRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, doctor, null, at(4), 30)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), null, 30)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(4), null)), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void timesThatAreNotOnAWholeMinuteAreRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0).plusSeconds(30), at(4), 30)),
            ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(4).plusMillis(500), 30)),
            ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void anEndThatIsNotAfterTheStartIsRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, doctor, at(4), at(4), 30)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(4), at(2), 30)), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void aSlotLengthOutsideTheRangeIsRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(4), 4)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(4), 241)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(4), 0)), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void aWindowLongerThanTwentyFourHoursIsRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(25), 60)), ErrorCode.VALIDATION_FAILED);
        assertThat(service.create(desk, doctor, at(100), at(124), 60).slotCount()).isEqualTo(24);
    }

    @Test
    void aWindowThatIsNotAWholeNumberOfSlotsIsRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, doctor, at(0), at(0).plus(Duration.ofMinutes(100)), 30)),
            ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void aWindowThatStartsInThePastIsRefused() {
        long doctor = newDoctor();
        long desk = newReceptionist();
        Instant past = Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.HOURS);

        assertCode(catchThrowable(() -> service.create(desk, doctor, past, past.plus(Duration.ofHours(2)), 30)),
            ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void anUnknownInactiveOrNonDoctorProviderIsNotFound() {
        long desk = newReceptionist();

        assertCode(catchThrowable(() -> service.create(desk, 999_999_999L, at(0), at(4), 30)), ErrorCode.RESOURCE_NOT_FOUND);
        long nurse = newUser("NURSE", "ACTIVE");
        assertCode(catchThrowable(() -> service.create(desk, nurse, at(0), at(4), 30)), ErrorCode.RESOURCE_NOT_FOUND);
        long gone = newUser("DOCTOR", "INACTIVE");
        assertCode(catchThrowable(() -> service.create(desk, gone, at(0), at(4), 30)), ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(catchThrowable(() -> service.list(gone, at(0), at(48))), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void listsOnlyActiveWindowsInTheRangeOrderedByStart() {
        long doctor = newDoctor();
        long desk = newReceptionist();
        service.create(desk, doctor, at(30), at(32), 30);
        service.create(desk, doctor, at(0), at(2), 30);
        service.create(desk, doctor, at(10), at(12), 30);
        service.create(desk, newDoctor(), at(0), at(2), 30);
        jdbc.update("insert into provider_availability (provider_id, start_time, end_time, slot_minutes, status, created_by) "
            + "values (?, ?::timestamptz, ?::timestamptz, 30, 'WITHDRAWN', ?)", doctor, at(5).toString(), at(7).toString(), desk);

        List<AvailabilityView> found = service.list(doctor, at(-1), at(20));

        assertThat(found).extracting(AvailabilityView::startTime).containsExactly(at(0), at(10));
        assertThat(found).extracting(AvailabilityView::providerId).containsOnly(doctor);
    }

    @Test
    void aWindowThatOnlyPartlyOverlapsTheRangeIsListedButOneThatTouchesIsNot() {
        long doctor = newDoctor();
        long desk = newReceptionist();
        service.create(desk, doctor, at(0), at(4), 30);

        assertThat(service.list(doctor, at(3), at(10))).hasSize(1);
        assertThat(service.list(doctor, at(4), at(10))).isEmpty();
        assertThat(service.list(doctor, at(-5), at(0))).isEmpty();
    }

    @Test
    void theListRangeIsValidated() {
        long doctor = newDoctor();

        assertCode(catchThrowable(() -> service.list(doctor, null, at(10))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.list(doctor, at(0), null)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.list(doctor, at(10), at(10))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.list(doctor, at(10), at(0))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.list(doctor, at(0), at(0).plus(Duration.ofDays(63)))),
            ErrorCode.VALIDATION_FAILED);
        assertThat(service.list(doctor, at(0), at(0).plus(Duration.ofDays(62)))).isEmpty();
    }
}