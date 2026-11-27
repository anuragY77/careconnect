package com.careconnect.scheduling.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.auth.domain.AppUser;
import com.careconnect.auth.domain.Role;
import com.careconnect.auth.repository.AppUserRepository;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "careconnect.login.ip-max-failures=1000")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProviderAvailabilityApiIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-42";
    private static final Instant BASE = Instant.now().plus(Duration.ofDays(50)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    private record Login(String token, long userId) { }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    private long newPatient() throws Exception {
        String body = "{\"firstName\":\"Asha\",\"lastName\":\"Av" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
            + "\",\"dateOfBirth\":\"1990-05-17\",\"sex\":\"FEMALE\"}";
        String created = mvc.perform(post("/api/patients").header("Authorization", login(Role.RECEPTIONIST).token())
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.patientId")).longValue();
    }

    private Login login(Role role) throws Exception {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Long patientId = role == Role.PATIENT ? newPatient() : null;
        AppUser user = users.save(AppUser.create(name, encoder.encode(PASSWORD), "Dr " + name, name + "@example.org", role, patientId, false));
        String json = "{\"username\":\"" + name + "\",\"password\":\"" + PASSWORD + "\"}";
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Login("Bearer " + JsonPath.read(body, "$.accessToken"), user.getId());
    }

    private static Instant at(int hours) {
        return BASE.plus(Duration.ofHours(hours));
    }

    private static String window(Instant start, Instant end, Object slot) {
        return "{\"startTime\":\"" + start + "\",\"endTime\":\"" + end + "\",\"slotMinutes\":" + slot + "}";
    }

    private ResultActions create(String token, long providerId, String body) throws Exception {
        var request = post("/api/providers/" + providerId + "/availability").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions list(String token, long providerId, String from, String to) throws Exception {
        var request = get("/api/providers/" + providerId + "/availability");
        if (from != null) {
            request.param("from", from);
        }
        if (to != null) {
            request.param("to", to);
        }
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions providers(String token) throws Exception {
        var request = get("/api/providers");
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    @Test
    void aReceptionistCreatesAWindowAndGetsItBack() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);

        create(desk.token(), doctor.userId(), window(at(0), at(4), 30))
            .andExpect(status().isCreated())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().string("Location", containsString("/api/providers/" + doctor.userId() + "/availability/")))
            .andExpect(jsonPath("$.providerId").value(doctor.userId()))
            .andExpect(jsonPath("$.slotMinutes").value(30))
            .andExpect(jsonPath("$.slotCount").value(8))
            .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void anOverlappingWindowIsAConflict() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);
        create(desk.token(), doctor.userId(), window(at(0), at(4), 30)).andExpect(status().isCreated());

        create(desk.token(), doctor.userId(), window(at(3), at(6), 30))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        create(desk.token(), doctor.userId(), window(at(4), at(6), 30)).andExpect(status().isCreated());
    }

    @Test
    void onlyAReceptionistMayCreate() throws Exception {
        Login doctor = login(Role.DOCTOR);
        String body = window(at(0), at(4), 30);

        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            create(login(role).token(), doctor.userId(), body).andExpect(status().isForbidden());
        }
        create(null, doctor.userId(), body).andExpect(status().isUnauthorized());
    }

    @Test
    void missingAndMalformedFieldsAreBadRequests() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);

        create(desk.token(), doctor.userId(), "{\"endTime\":\"" + at(4) + "\",\"slotMinutes\":30}")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        create(desk.token(), doctor.userId(), "{\"startTime\":\"" + at(0) + "\",\"endTime\":\"" + at(4) + "\"}")
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        create(desk.token(), doctor.userId(), "{\"startTime\":\"tomorrow\",\"endTime\":\"" + at(4) + "\",\"slotMinutes\":30}")
            .andExpect(status().isBadRequest());
        create(desk.token(), doctor.userId(), "not json").andExpect(status().isBadRequest());
    }

    @Test
    void businessRuleViolationsAreBadRequests() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);
        Instant past = Instant.now().minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.HOURS);

        create(desk.token(), doctor.userId(), window(at(4), at(0), 30)).andExpect(status().isBadRequest());
        create(desk.token(), doctor.userId(), window(at(0), at(4), 3)).andExpect(status().isBadRequest());
        create(desk.token(), doctor.userId(), window(at(0), at(26), 60)).andExpect(status().isBadRequest());
        create(desk.token(), doctor.userId(), window(at(0), at(0).plus(Duration.ofMinutes(100)), 30))
            .andExpect(status().isBadRequest());
        create(desk.token(), doctor.userId(), window(past, past.plus(Duration.ofHours(2)), 30))
            .andExpect(status().isBadRequest());
    }

    @Test
    void anUnknownOrNonDoctorProviderIsNotFound() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login nurse = login(Role.NURSE);

        create(desk.token(), 999_999_999L, window(at(0), at(4), 30)).andExpect(status().isNotFound());
        create(desk.token(), nurse.userId(), window(at(0), at(4), 30)).andExpect(status().isNotFound());
        list(desk.token(), nurse.userId(), at(0).toString(), at(10).toString()).andExpect(status().isNotFound());
    }

    @Test
    void receptionistDoctorAndNurseCanListAvailability() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);
        create(desk.token(), doctor.userId(), window(at(0), at(2), 30)).andExpect(status().isCreated());
        create(desk.token(), doctor.userId(), window(at(10), at(12), 30)).andExpect(status().isCreated());

        for (Role role : new Role[] {Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE}) {
            list(login(role).token(), doctor.userId(), at(-1).toString(), at(20).toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].startTime").value(at(0).toString()))
                .andExpect(jsonPath("$[1].startTime").value(at(10).toString()));
        }
    }

    @Test
    void otherRolesAndAnonymousCannotListAvailability() throws Exception {
        Login doctor = login(Role.DOCTOR);
        String from = at(0).toString();
        String to = at(10).toString();

        for (Role role : new Role[] {Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            list(login(role).token(), doctor.userId(), from, to).andExpect(status().isForbidden());
        }
        list(null, doctor.userId(), from, to).andExpect(status().isUnauthorized());
    }

    @Test
    void theListNeedsAValidRange() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);

        list(desk.token(), doctor.userId(), null, at(10).toString()).andExpect(status().isBadRequest());
        list(desk.token(), doctor.userId(), at(0).toString(), null).andExpect(status().isBadRequest());
        list(desk.token(), doctor.userId(), at(10).toString(), at(0).toString()).andExpect(status().isBadRequest());
        list(desk.token(), doctor.userId(), "yesterday", at(0).toString()).andExpect(status().isBadRequest());
        list(desk.token(), doctor.userId(), at(0).toString(), at(0).plus(Duration.ofDays(70)).toString())
            .andExpect(status().isBadRequest());
    }

    @Test
    void theProviderListHasActiveDoctorsOnlyAndIsRoleRestricted() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Login nurse = login(Role.NURSE);

        for (Role role : new Role[] {Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE}) {
            providers(login(role).token())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].providerId", hasItem((int) doctor.userId())))
                .andExpect(jsonPath("$[*].providerId", not(hasItem((int) nurse.userId()))));
        }
        providers(login(Role.PHARMACIST).token()).andExpect(status().isForbidden());
        providers(login(Role.PATIENT).token()).andExpect(status().isForbidden());
        providers(null).andExpect(status().isUnauthorized());
    }
}