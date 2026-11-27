package com.careconnect.scheduling.api;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
class SlotApiIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-42";
    private static final Instant BASE = Instant.now().plus(Duration.ofDays(55)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(9));

    private record Login(String token, long userId) { }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    private long newPatient() throws Exception {
        String body = "{\"firstName\":\"Asha\",\"lastName\":\"Sl" + UUID.randomUUID().toString().replace("-", "").substring(0, 10)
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

    private void window(String token, long providerId, Instant start, Instant end, int slot) throws Exception {
        String body = "{\"startTime\":\"" + start + "\",\"endTime\":\"" + end + "\",\"slotMinutes\":" + slot + "}";
        mvc.perform(post("/api/providers/" + providerId + "/availability").header("Authorization", token)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
    }

    private ResultActions slots(String token, long providerId, String from, String to) throws Exception {
        var request = get("/api/providers/" + providerId + "/slots");
        if (from != null) {
            request.param("from", from);
        }
        if (to != null) {
            request.param("to", to);
        }
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    @Test
    void receptionistDoctorAndNurseSeeTheSlotsInOrder() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);
        window(desk.token(), doctor.userId(), at(0), at(2), 30);

        for (Role role : new Role[] {Role.RECEPTIONIST, Role.DOCTOR, Role.NURSE}) {
            slots(login(role).token(), doctor.userId(), at(-1).toString(), at(5).toString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(4)))
                .andExpect(jsonPath("$[0].startTime").value(at(0).toString()))
                .andExpect(jsonPath("$[0].endTime").value(at(0).plus(Duration.ofMinutes(30)).toString()))
                .andExpect(jsonPath("$[3].endTime").value(at(2).toString()));
        }
    }

    @Test
    void aProviderWithoutWindowsReturnsAnEmptyList() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);

        slots(desk.token(), doctor.userId(), at(0).toString(), at(24).toString())
            .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void otherRolesAndAnonymousCannotSeeSlots() throws Exception {
        Login doctor = login(Role.DOCTOR);
        String from = at(0).toString();
        String to = at(5).toString();

        for (Role role : new Role[] {Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            slots(login(role).token(), doctor.userId(), from, to).andExpect(status().isForbidden());
        }
        slots(null, doctor.userId(), from, to).andExpect(status().isUnauthorized());
    }

    @Test
    void aBadRangeIsABadRequest() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login doctor = login(Role.DOCTOR);

        slots(desk.token(), doctor.userId(), null, at(5).toString()).andExpect(status().isBadRequest());
        slots(desk.token(), doctor.userId(), at(0).toString(), null).andExpect(status().isBadRequest());
        slots(desk.token(), doctor.userId(), at(5).toString(), at(0).toString()).andExpect(status().isBadRequest());
        slots(desk.token(), doctor.userId(), "soon", at(0).toString()).andExpect(status().isBadRequest());
        slots(desk.token(), doctor.userId(), at(0).toString(), at(0).plus(Duration.ofDays(20)).toString())
            .andExpect(status().isBadRequest());
    }

    @Test
    void anUnknownOrNonDoctorProviderIsNotFound() throws Exception {
        Login desk = login(Role.RECEPTIONIST);
        Login nurse = login(Role.NURSE);

        slots(desk.token(), 999_999_999L, at(0).toString(), at(5).toString()).andExpect(status().isNotFound());
        slots(desk.token(), nurse.userId(), at(0).toString(), at(5).toString()).andExpect(status().isNotFound());
    }
}
