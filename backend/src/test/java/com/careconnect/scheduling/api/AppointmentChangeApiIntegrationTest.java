package com.careconnect.scheduling.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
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
class AppointmentChangeApiIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-42";
    private static final Instant BASE = Instant.now().plus(Duration.ofDays(75)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    private record Login(String token, long userId) { }

    private record Booked(long id, long version) { }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    private long newPatient() throws Exception {
        String body = "{\"firstName\":\"Asha\",\"lastName\":\"Ch" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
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

    private static Instant slot(int index) {
        return BASE.plus(Duration.ofMinutes(30L * index));
    }

    private void addWindow(String deskToken, long doctorId, Instant start, Instant end, int slotMinutes) throws Exception {
        String body = "{\"startTime\":\"" + start + "\",\"endTime\":\"" + end + "\",\"slotMinutes\":" + slotMinutes + "}";
        mvc.perform(post("/api/providers/" + doctorId + "/availability").header("Authorization", deskToken)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }

    private long doctorWithWindow(String deskToken) throws Exception {
        Login doctor = login(Role.DOCTOR);
        addWindow(deskToken, doctor.userId(), slot(0), slot(8), 30);
        return doctor.userId();
    }

    private Booked bookAt(String deskToken, long doctorId, Instant start) throws Exception {
        String body = "{\"patientId\":" + newPatient() + ",\"providerId\":" + doctorId + ",\"slotStart\":\"" + start + "\"}";
        String created = mvc.perform(post("/api/appointments").header("Authorization", deskToken)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new Booked(((Number) JsonPath.read(created, "$.appointmentId")).longValue(),
            ((Number) JsonPath.read(created, "$.version")).longValue());
    }

    private ResultActions cancel(String token, Object id, String body) throws Exception {
        var request = post("/api/appointments/" + id + "/cancel").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions reschedule(String token, Object id, String body) throws Exception {
        var request = post("/api/appointments/" + id + "/reschedule").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private static String cancelBody(long version, String reason) {
        return "{\"version\":" + version + (reason == null ? "" : ",\"reason\":\"" + reason + "\"") + "}";
    }

    private static String moveBody(Long version, Object slotStart) {
        return "{" + (version == null ? "" : "\"version\":" + version) + (version != null && slotStart != null ? "," : "")
            + (slotStart == null ? "" : "\"slotStart\":\"" + slotStart + "\"") + "}";
    }

    @Test
    void aReceptionistCancelsAndTheSlotComesBack() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(2));

        cancel(desk.token(), booked.id(), cancelBody(booked.version(), "Patient unwell"))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$.status").value("CANCELLED"))
            .andExpect(jsonPath("$.cancelledReason").value("Patient unwell"))
            .andExpect(jsonPath("$.lateCancellation").value(false))
            .andExpect(jsonPath("$.version").value(booked.version() + 1));

        mvc.perform(get("/api/providers/" + doctor + "/slots").param("from", slot(-1).toString())
                .param("to", slot(10).toString()).header("Authorization", desk.token()))
            .andExpect(jsonPath("$[*].startTime", hasItem(slot(2).toString())));
    }

    @Test
    void aCancellationInsideTheNoticeWindowIsFlaggedLate() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);
        Instant soon = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(2));
        addWindow(desk.token(), doctor.userId(), soon, soon.plus(Duration.ofHours(2)), 60);
        Booked booked = bookAt(desk.token(), doctor.userId(), soon);

        cancel(desk.token(), booked.id(), cancelBody(booked.version(), "Cannot come"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.lateCancellation").value(true));
    }

    @Test
    void aSecondCancelAndAStaleVersionAreRefused() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(1));

        cancel(desk.token(), booked.id(), cancelBody(booked.version() + 4, "Stale"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OPTIMISTIC_LOCK_CONFLICT"));
        cancel(desk.token(), booked.id(), cancelBody(booked.version(), "First")).andExpect(status().isOk());
        cancel(desk.token(), booked.id(), cancelBody(booked.version() + 1, "Again"))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }

    @Test
    void cancelNeedsAVersionAndAReason() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(1));

        cancel(desk.token(), booked.id(), cancelBody(booked.version(), null)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        cancel(desk.token(), booked.id(), cancelBody(booked.version(), "   ")).andExpect(status().isBadRequest());
        cancel(desk.token(), booked.id(), cancelBody(booked.version(), "x".repeat(256))).andExpect(status().isBadRequest());
        cancel(desk.token(), booked.id(), "{\"reason\":\"No version\"}").andExpect(status().isBadRequest());
        cancel(desk.token(), booked.id(), "not json").andExpect(status().isBadRequest());
    }

    @Test
    void aReceptionistReschedulesToAFreeSlot() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(1));

        reschedule(desk.token(), booked.id(), moveBody(booked.version(), slot(5)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$.appointmentId").value(booked.id()))
            .andExpect(jsonPath("$.slotStart").value(slot(5).toString()))
            .andExpect(jsonPath("$.slotEnd").value(slot(6).toString()))
            .andExpect(jsonPath("$.status").value("BOOKED"))
            .andExpect(jsonPath("$.version").value(booked.version() + 1));

        mvc.perform(get("/api/providers/" + doctor + "/slots").param("from", slot(-1).toString())
                .param("to", slot(10).toString()).header("Authorization", desk.token()))
            .andExpect(jsonPath("$[*].startTime", hasItem(slot(1).toString())))
            .andExpect(jsonPath("$[*].startTime", not(hasItem(slot(5).toString()))));
    }

    @Test
    void reschedulingOntoABookedSlotIsSlotTaken() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked mine = bookAt(desk.token(), doctor, slot(1));
        bookAt(desk.token(), doctor, slot(3));

        reschedule(desk.token(), mine.id(), moveBody(mine.version(), slot(3)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SLOT_TAKEN"));
    }

    @Test
    void badRescheduleRequestsAreRefused() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(1));
        Instant past = Instant.now().minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.HOURS);

        reschedule(desk.token(), booked.id(), moveBody(null, slot(2))).andExpect(status().isBadRequest());
        reschedule(desk.token(), booked.id(), moveBody(booked.version(), null)).andExpect(status().isBadRequest());
        reschedule(desk.token(), booked.id(), moveBody(booked.version(), "soon")).andExpect(status().isBadRequest());
        reschedule(desk.token(), booked.id(), moveBody(booked.version(), past)).andExpect(status().isBadRequest());
        reschedule(desk.token(), booked.id(), moveBody(booked.version(), slot(1))).andExpect(status().isUnprocessableEntity());
        reschedule(desk.token(), booked.id(), moveBody(booked.version(), slot(2).plus(Duration.ofMinutes(10))))
            .andExpect(status().isUnprocessableEntity());
        reschedule(desk.token(), booked.id(), moveBody(booked.version() + 2, slot(2))).andExpect(status().isConflict());
        reschedule(desk.token(), 999_999_999L, moveBody(0L, slot(2))).andExpect(status().isNotFound());
    }

    @Test
    void onlyAReceptionistMayCancelOrReschedule() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(1));

        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            String token = login(role).token();
            cancel(token, booked.id(), cancelBody(booked.version(), "Reason")).andExpect(status().isForbidden());
            reschedule(token, booked.id(), moveBody(booked.version(), slot(2))).andExpect(status().isForbidden());
        }
        cancel(null, booked.id(), cancelBody(booked.version(), "Reason")).andExpect(status().isUnauthorized());
        reschedule(null, booked.id(), moveBody(booked.version(), slot(2))).andExpect(status().isUnauthorized());
    }

    @Test
    void aCancelledAppointmentReadsBackWithItsCancellationDetails() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        Booked booked = bookAt(desk.token(), doctor, slot(1));
        cancel(desk.token(), booked.id(), cancelBody(booked.version(), "Moved away")).andExpect(status().isOk());

        mvc.perform(get("/api/appointments/" + booked.id()).header("Authorization", login(Role.DOCTOR).token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"))
            .andExpect(jsonPath("$.cancelledReason").value("Moved away"))
            .andExpect(jsonPath("$.cancelledAt").isNotEmpty());
    }
}