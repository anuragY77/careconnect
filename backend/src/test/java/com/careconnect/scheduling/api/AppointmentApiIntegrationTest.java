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
class AppointmentApiIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-42";
    private static final Instant BASE = Instant.now().plus(Duration.ofDays(65)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    private record Login(String token, long userId) { }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    private long newPatient() throws Exception {
        String body = "{\"firstName\":\"Asha\",\"lastName\":\"Bk" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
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

    private long doctorWithWindow(String deskToken) throws Exception {
        Login doctor = login(Role.DOCTOR);
        String body = "{\"startTime\":\"" + slot(0) + "\",\"endTime\":\"" + slot(8) + "\",\"slotMinutes\":30}";
        mvc.perform(post("/api/providers/" + doctor.userId() + "/availability").header("Authorization", deskToken)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        return doctor.userId();
    }

    private static String booking(Object patientId, Object providerId, Object slotStart, String reason) {
        StringBuilder json = new StringBuilder("{");
        if (patientId != null) {
            json.append("\"patientId\":").append(patientId).append(',');
        }
        if (providerId != null) {
            json.append("\"providerId\":").append(providerId).append(',');
        }
        if (slotStart != null) {
            json.append("\"slotStart\":\"").append(slotStart).append("\",");
        }
        if (reason != null) {
            json.append("\"reason\":\"").append(reason).append("\",");
        }
        if (json.charAt(json.length() - 1) == ',') {
            json.setLength(json.length() - 1);
        }
        return json.append('}').toString();
    }

    private ResultActions book(String token, String body) throws Exception {
        var request = post("/api/appointments").contentType(MediaType.APPLICATION_JSON).content(body);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions fetch(String token, Object id) throws Exception {
        var request = get("/api/appointments/" + id);
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    @Test
    void aReceptionistBooksAFreeSlot() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        long patient = newPatient();

        book(desk.token(), booking(patient, doctor, slot(2), "Follow-up"))
            .andExpect(status().isCreated())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().string("Location", containsString("/api/appointments/")))
            .andExpect(jsonPath("$.patientId").value(patient))
            .andExpect(jsonPath("$.providerId").value(doctor))
            .andExpect(jsonPath("$.slotStart").value(slot(2).toString()))
            .andExpect(jsonPath("$.slotEnd").value(slot(3).toString()))
            .andExpect(jsonPath("$.reason").value("Follow-up"))
            .andExpect(jsonPath("$.status").value("BOOKED"))
            .andExpect(jsonPath("$.bookedBy").value(desk.userId()));
    }

    @Test
    void theSameSlotBookedAgainIsRefusedWithSlotTaken() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        book(desk.token(), booking(newPatient(), doctor, slot(1), null)).andExpect(status().isCreated());

        book(desk.token(), booking(newPatient(), doctor, slot(1), null))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("SLOT_TAKEN"));
    }

    @Test
    void aBookedSlotDisappearsFromTheSlotList() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        String from = slot(-1).toString();
        String to = slot(10).toString();
        mvc.perform(get("/api/providers/" + doctor + "/slots").param("from", from).param("to", to)
            .header("Authorization", desk.token())).andExpect(jsonPath("$", hasSize(8)));

        book(desk.token(), booking(newPatient(), doctor, slot(3), null)).andExpect(status().isCreated());

        mvc.perform(get("/api/providers/" + doctor + "/slots").param("from", from).param("to", to)
                .header("Authorization", desk.token()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(7)))
            .andExpect(jsonPath("$[*].startTime", not(hasItem(slot(3).toString()))));
    }

    @Test
    void onlyAReceptionistMayBook() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        long patient = newPatient();
        String body = booking(patient, doctor, slot(0), null);

        for (Role role : new Role[] {Role.DOCTOR, Role.NURSE, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            book(login(role).token(), body).andExpect(status().isForbidden());
        }
        book(null, body).andExpect(status().isUnauthorized());
    }

    @Test
    void missingAndMalformedFieldsAreBadRequests() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        long patient = newPatient();

        book(desk.token(), booking(null, doctor, slot(0), null)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        book(desk.token(), booking(patient, null, slot(0), null)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        book(desk.token(), booking(patient, doctor, null, null)).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        book(desk.token(), booking(patient, doctor, "soon", null)).andExpect(status().isBadRequest());
        book(desk.token(), booking(patient, doctor, slot(0), "x".repeat(256))).andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        book(desk.token(), "not json").andExpect(status().isBadRequest());
    }

    @Test
    void aTimeThatIsNotASlotIsUnprocessableAndAPastSlotIsABadRequest() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        long patient = newPatient();
        Instant past = Instant.now().minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.HOURS);

        book(desk.token(), booking(patient, doctor, slot(0).plus(Duration.ofMinutes(10)), null))
            .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        book(desk.token(), booking(patient, doctor, slot(8), null)).andExpect(status().isUnprocessableEntity());
        book(desk.token(), booking(patient, doctor, past, null)).andExpect(status().isBadRequest());
    }

    @Test
    void anUnknownPatientOrProviderIsNotFound() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        long patient = newPatient();
        Login nurse = login(Role.NURSE);

        book(desk.token(), booking(999_999_999L, doctor, slot(0), null)).andExpect(status().isNotFound());
        book(desk.token(), booking(patient, 999_999_999L, slot(0), null)).andExpect(status().isNotFound());
        book(desk.token(), booking(patient, nurse.userId(), slot(0), null)).andExpect(status().isNotFound());
    }

    @Test
    void receptionistDoctorAndNurseCanReadAnAppointment() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        String created = book(desk.token(), booking(newPatient(), doctor, slot(4), "Check"))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.appointmentId")).longValue();

        for (Role role : new Role[] {Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE}) {
            fetch(login(role).token(), id)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.appointmentId").value(id))
                .andExpect(jsonPath("$.status").value("BOOKED"));
        }
    }

    @Test
    void otherRolesAndAnonymousCannotReadAndAnUnknownIdIsNotFound() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        long doctor = doctorWithWindow(desk.token());
        String created = book(desk.token(), booking(newPatient(), doctor, slot(5), null))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.appointmentId")).longValue();

        for (Role role : new Role[] {Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            fetch(login(role).token(), id).andExpect(status().isForbidden());
        }
        fetch(null, id).andExpect(status().isUnauthorized());
        fetch(desk.token(), 999_999_999L).andExpect(status().isNotFound());
    }
}
