package com.careconnect.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ProviderDirectoryIntegrationTest {

    @Autowired
    private ProviderDirectory directory;

    @Autowired
    private JdbcTemplate jdbc;

    private long newUser(String role, String status, String fullName) {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return jdbc.queryForObject("insert into app_user (username, password_hash, full_name, email, role, status) "
            + "values (?, 'hash', ?, ?, ?, ?) returning user_id", Long.class, name, fullName, name + "@example.org", role, status);
    }

    @Test
    void anActiveDoctorIsFound() {
        long id = newUser("DOCTOR", "ACTIVE", "Dr Found");

        assertThat(directory.find(id)).contains(new ProviderView(id, "Dr Found"));
    }

    @Test
    void anInactiveDoctorIsNotFound() {
        assertThat(directory.find(newUser("DOCTOR", "INACTIVE", "Dr Gone"))).isEmpty();
    }

    @Test
    void aUserWhoIsNotADoctorIsNotFound() {
        assertThat(directory.find(newUser("NURSE", "ACTIVE", "Nurse N"))).isEmpty();
        assertThat(directory.find(newUser("RECEPTIONIST", "ACTIVE", "Desk D"))).isEmpty();
    }

    @Test
    void anUnknownUserIsNotFound() {
        assertThat(directory.find(999_999_999L)).isEmpty();
    }

    @Test
    void activeProvidersAreOnlyActiveDoctorsOrderedByName() {
        String tag = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        long b = newUser("DOCTOR", "ACTIVE", "Zz" + tag + " B");
        long a = newUser("DOCTOR", "ACTIVE", "Zz" + tag + " A");
        newUser("DOCTOR", "INACTIVE", "Zz" + tag + " C");
        newUser("NURSE", "ACTIVE", "Zz" + tag + " D");

        List<ProviderView> mine = directory.activeProviders().stream()
            .filter(p -> p.fullName().startsWith("Zz" + tag)).toList();

        assertThat(mine).extracting(ProviderView::userId).containsExactly(a, b);
    }
}