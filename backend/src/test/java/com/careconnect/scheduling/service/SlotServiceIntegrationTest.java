package com.careconnect.scheduling.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SlotServiceIntegrationTest {

    private static final Instant BASE = Instant.now().plus(Duration.ofDays(45)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    @Autowired
    private SlotService slots;

    @Autowired
    private AvailabilityService availability;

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

    private static Instant at(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    private static void assertCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    @Test
    void aWindowIsCutIntoBackToBackSlots() {
        long doctor = newDoctor();
        availability.create(newUser("RECEPTIONIST", "ACTIVE"), doctor, at(0), at(2), 30);

        List<SlotView> found = slots.list(doctor, at(-1), at(5));

        assertThat(found).hasSize(4);
        assertThat(found.get(0)).isEqualTo(new SlotView(at(0), at(0).plus(Duration.ofMinutes(30))));
        assertThat(found.get(3).endTime()).isEqualTo(at(2));
        for (int i = 1; i < found.size(); i++) {
            assertThat(found.get(i).startTime()).isEqualTo(found.get(i - 1).endTime());
        }
    }

    @Test
    void eachWindowKeepsItsOwnSlotLengthAndSlotsAreOrdered() {
        long doctor = newDoctor();
        long desk = newUser("RECEPTIONIST", "ACTIVE");
        availability.create(desk, doctor, at(10), at(12), 60);
        availability.create(desk, doctor, at(0), at(1), 20);

        List<SlotView> found = slots.list(doctor, at(-1), at(20));

        assertThat(found).hasSize(5);
        assertThat(found).extracting(SlotView::startTime).isSorted();
        assertThat(found.get(0).endTime()).isEqualTo(at(0).plus(Duration.ofMinutes(20)));
        assertThat(found.get(3)).isEqualTo(new SlotView(at(10), at(11)));
    }

    @Test
    void aRangeStartingInsideAWindowDropsTheEarlierSlots() {
        long doctor = newDoctor();
        availability.create(newUser("RECEPTIONIST", "ACTIVE"), doctor, at(0), at(2), 30);

        List<SlotView> found = slots.list(doctor, at(1), at(5));

        assertThat(found).extracting(SlotView::startTime).containsExactly(at(1), at(1).plus(Duration.ofMinutes(30)));
    }

    @Test
    void aRangeEndingInsideAWindowDropsTheLaterSlots() {
        long doctor = newDoctor();
        availability.create(newUser("RECEPTIONIST", "ACTIVE"), doctor, at(0), at(2), 30);

        List<SlotView> found = slots.list(doctor, at(-1), at(1));

        assertThat(found).extracting(SlotView::startTime).containsExactly(at(0), at(0).plus(Duration.ofMinutes(30)));
    }

    @Test
    void withdrawnWindowsAndOtherProvidersGiveNoSlots() {
        long doctor = newDoctor();
        long desk = newUser("RECEPTIONIST", "ACTIVE");
        availability.create(desk, newDoctor(), at(0), at(2), 30);
        jdbc.update("insert into provider_availability (provider_id, start_time, end_time, slot_minutes, status, created_by) "
            + "values (?, ?::timestamptz, ?::timestamptz, 30, 'WITHDRAWN', ?)", doctor, at(0).toString(), at(2).toString(), desk);

        assertThat(slots.list(doctor, at(-1), at(5))).isEmpty();
    }

    @Test
    void slotsThatAlreadyStartedAreNotOffered() {
        long doctor = newDoctor();
        long desk = newUser("RECEPTIONIST", "ACTIVE");
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        jdbc.update("insert into provider_availability (provider_id, start_time, end_time, slot_minutes, status, created_by) "
            + "values (?, ?::timestamptz, ?::timestamptz, 60, 'ACTIVE', ?)", doctor, hour.minus(Duration.ofHours(2)).toString(),
            hour.plus(Duration.ofHours(2)).toString(), desk);

        List<SlotView> found = slots.list(doctor, hour.minus(Duration.ofHours(3)), hour.plus(Duration.ofHours(3)));

        assertThat(found).extracting(SlotView::startTime).doesNotContain(hour.minus(Duration.ofHours(2)), hour.minus(Duration.ofHours(1)));
        assertThat(found).extracting(SlotView::startTime).contains(hour.plus(Duration.ofHours(1)));
    }

    @Test
    void aProviderWithoutWindowsHasNoSlots() {
        assertThat(slots.list(newDoctor(), at(0), at(24))).isEmpty();
    }

    @Test
    void anUnknownInactiveOrNonDoctorProviderIsNotFound() {
        assertCode(catchThrowable(() -> slots.list(999_999_999L, at(0), at(5))), ErrorCode.RESOURCE_NOT_FOUND);
        long nurse = newUser("NURSE", "ACTIVE");
        assertCode(catchThrowable(() -> slots.list(nurse, at(0), at(5))), ErrorCode.RESOURCE_NOT_FOUND);
        long gone = newUser("DOCTOR", "INACTIVE");
        assertCode(catchThrowable(() -> slots.list(gone, at(0), at(5))), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void theRangeIsValidated() {
        long doctor = newDoctor();

        assertCode(catchThrowable(() -> slots.list(doctor, null, at(5))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> slots.list(doctor, at(0), null)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> slots.list(doctor, at(5), at(5))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> slots.list(doctor, at(5), at(0))), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> slots.list(doctor, at(0), at(0).plus(Duration.ofDays(15)))), ErrorCode.VALIDATION_FAILED);
        assertThat(slots.list(doctor, at(0), at(0).plus(Duration.ofDays(14)))).isEmpty();
    }
}
