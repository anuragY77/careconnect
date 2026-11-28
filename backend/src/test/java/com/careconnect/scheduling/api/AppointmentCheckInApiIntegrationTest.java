package com.careconnect.scheduling.api;

import static org.hamcrest.Matchers.containsString;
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

@SpringBootTest(properties = {"careconnect.login.ip-max-failures=1000", "careconnect.scheduling.check-in-early-minutes=180"})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AppointmentCheckInApiIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-42";
    private static final Instant SOON = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(2));
    private static final Instant FAR = Instant.now().plus(Duration.ofDays(85)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    private record Login(String token, long userId) { }

    private record Booked(long id, long version, long patientId) { }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    private long newPatient() throws Exception {
        String body = "{\"firstName\":\"Asha\",\"lastName\":\"Ci" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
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

    private Booked bookWithWindowAt(String deskToken, Instant start) throws Exception {
        Login doctor = login(Role.DOCTOR);
        String window = "{\"startTime\":\"" + start + "\",\"endTime\":\"" + start.plus(Duration.ofHours(2)) + "\",\"slotMinutes\":60}";
        mvc.perform(post("/api/providers/" + doctor.userId() + "/availability").header("Authorization", deskToken)
            .contentType(MediaType.APPLICATION_JSON).content(window)).andExpect(status().isCreated());
        long patient = newPatient();
        String body = "{\"patientId\":" + patient + ",\"providerId\":" + doctor.userId() + ",\"slotStart\":\"" + start + "\"}";
        String created = mvc.perform(post("/api/appointments").header("Authorization", deskToken)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new Booked(((Number) JsonPath.read(created, "$.appointmentId")).longValue(),
            ((Number) JsonPath.read(created, "$.version")).longValue(), patient);
    }

    private ResultActions checkIn(String token, Object id, String body) throws Exception {
        var request = post("/api/appointments/" + id + "/check-in").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions readEncounter(String token, Object id) throws Exception {
        var request = get("/api/encounters/" + id);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private static String versionBody(long version) {
        return "{\"version\":" + version + "}";
    }

    @Test
    void aReceptionistChecksInAndAnEncounterOpensThatClinicalStaffCanRead() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Booked booked = bookWithWindowAt(desk.token(), SOON);

        String body = checkIn(desk.token(), booked.id(), versionBody(booked.version()))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$.appointmentId").value(booked.id()))
            .andExpect(jsonPath("$.patientId").value(booked.patientId()))
            .andExpect(jsonPath("$.status").value("CHECKED_IN"))
            .andExpect(jsonPath("$.version").value(booked.version() + 1))
            .andExpect(jsonPath("$.encounterId").isNumber())
            .andExpect(jsonPath("$.encounterOpenedAt").isNotEmpty())
            .andReturn().getResponse().getContentAsString();
        long encounterId = ((Number) JsonPath.read(body, "$.encounterId")).longValue();

        readEncounter(login(Role.DOCTOR).token(), encounterId)
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$.encounterId").value(encounterId))
            .andExpect(jsonPath("$.appointmentId").value(booked.id()))
            .andExpect(jsonPath("$.patientId").value(booked.patientId()))
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.openedBy").value(desk.userId()))
            .andExpect(jsonPath("$.closedAt").doesNotExist());
    }

    @Test
    void onlyDoctorsAndNursesMayReadAnEncounter() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Booked booked = bookWithWindowAt(desk.token(), SOON);
        String body = checkIn(desk.token(), booked.id(), versionBody(booked.version())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long encounterId = ((Number) JsonPath.read(body, "$.encounterId")).longValue();

        readEncounter(login(Role.NURSE).token(), encounterId).andExpect(status().isOk());
        for (Role role : new Role[] {Role.RECEPTIONIST, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            readEncounter(login(role).token(), encounterId).andExpect(status().isForbidden());
        }
        readEncounter(null, encounterId).andExpect(status().isUnauthorized());
        readEncounter(login(Role.DOCTOR).token(), 999_999_999L).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void aCancelledAppointmentCannotCheckIn() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Booked booked = bookWithWindowAt(desk.token(), SOON);
        mvc.perform(post("/api/appointments/" + booked.id() + "/cancel").header("Authorization", desk.token())
            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":" + booked.version() + ",\"reason\":\"Unwell\"}"))
            .andExpect(status().isOk());

        checkIn(desk.token(), booked.id(), versionBody(booked.version() + 1))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    void aSecondCheckInAndAStaleVersionAreRefused() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Booked booked = bookWithWindowAt(desk.token(), SOON);

        checkIn(desk.token(), booked.id(), versionBody(booked.version() + 4))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPTIMISTIC_LOCK_CONFLICT"));
        checkIn(desk.token(), booked.id(), versionBody(booked.version())).andExpect(status().isOk());
        checkIn(desk.token(), booked.id(), versionBody(booked.version() + 1))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    void badCheckInRequestsAreRefused() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Booked far = bookWithWindowAt(desk.token(), FAR);

        checkIn(desk.token(), far.id(), "{}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        checkIn(desk.token(), far.id(), "not json").andExpect(status().isBadRequest());
        checkIn(desk.token(), 999_999_999L, versionBody(0)).andExpect(status().isNotFound());
        checkIn(desk.token(), far.id(), versionBody(far.version())).andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    void onlyAReceptionistMayCheckIn() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Booked booked = bookWithWindowAt(desk.token(), SOON);

        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            checkIn(login(role).token(), booked.id(), versionBody(booked.version())).andExpect(status().isForbidden());
        }
        checkIn(null, booked.id(), versionBody(booked.version())).andExpect(status().isUnauthorized());
    }
}