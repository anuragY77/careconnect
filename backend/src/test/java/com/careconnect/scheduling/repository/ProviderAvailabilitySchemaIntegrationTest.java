package com.careconnect.scheduling.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ProviderAvailabilitySchemaIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    private long newDoctor() {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role) "
            + "values (?, 'hash', 'Dr X', ?, 'DOCTOR') returning user_id", Long.class, name, name + "@example.org");
    }

    private void insert(long provider, String start, String end, int slot, String status) {
        jdbc.update("insert into provider_availability (provider_id, start_time, end_time, slot_minutes, status, created_by) "
            + "values (?, ?::timestamptz, ?::timestamptz, ?, ?, ?)", provider, start, end, slot, status, provider);
    }

    private int count(long provider) {
        return jdbc.queryForObject("select count(*) from provider_availability where provider_id = ?", Integer.class, provider);
    }

    @Test
    void anOverlappingActiveWindowForTheSameProviderIsRejected() {
        long doctor = newDoctor();
        insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T12:00:00Z", 30, "ACTIVE");

        assertThatThrownBy(() -> insert(doctor, "2030-01-07T11:00:00Z", "2030-01-07T13:00:00Z", 30, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:30:00Z", "2030-01-07T10:00:00Z", 30, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(count(doctor)).isEqualTo(1);
    }

    @Test
    void windowsThatOnlyTouchAreAllowed() {
        long doctor = newDoctor();
        insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T12:00:00Z", 30, "ACTIVE");

        insert(doctor, "2030-01-07T12:00:00Z", "2030-01-07T14:00:00Z", 30, "ACTIVE");
        insert(doctor, "2030-01-07T07:00:00Z", "2030-01-07T09:00:00Z", 30, "ACTIVE");

        assertThat(count(doctor)).isEqualTo(3);
    }

    @Test
    void anotherProviderMayUseTheSameTime() {
        long first = newDoctor();
        long second = newDoctor();
        insert(first, "2030-01-07T09:00:00Z", "2030-01-07T12:00:00Z", 30, "ACTIVE");

        insert(second, "2030-01-07T09:00:00Z", "2030-01-07T12:00:00Z", 30, "ACTIVE");

        assertThat(count(second)).isEqualTo(1);
    }

    @Test
    void aWithdrawnWindowDoesNotBlockANewOne() {
        long doctor = newDoctor();
        insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T12:00:00Z", 30, "WITHDRAWN");

        insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T12:00:00Z", 30, "ACTIVE");

        assertThat(count(doctor)).isEqualTo(2);
    }

    @Test
    void aWindowThatIsNotAWholeNumberOfSlotsIsRejected() {
        long doctor = newDoctor();

        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T10:40:00Z", 30, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anEndThatIsNotAfterTheStartIsRejected() {
        long doctor = newDoctor();

        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T09:00:00Z", 30, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(doctor, "2030-01-07T10:00:00Z", "2030-01-07T09:00:00Z", 30, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aSlotLengthOutsideTheRangeIsRejected() {
        long doctor = newDoctor();

        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T10:00:00Z", 4, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:00:00Z", "2030-01-08T09:00:00Z", 241, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aWindowLongerThanTwentyFourHoursAndAnUnknownStatusAreRejected() {
        long doctor = newDoctor();

        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:00:00Z", "2030-01-08T10:00:00Z", 60, "ACTIVE"))
            .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert(doctor, "2030-01-07T09:00:00Z", "2030-01-07T10:00:00Z", 30, "DELETED"))
            .isInstanceOf(DataIntegrityViolationException.class);
    }
}