package com.careconnect.clinical.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.auth.domain.AppUser;
import com.careconnect.auth.domain.Role;
import com.careconnect.auth.repository.AppUserRepository;
import com.careconnect.clinical.EncounterTestData;
import com.careconnect.clinical.EncounterTestData.Ids;
import com.careconnect.patient.service.PatientService;
import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties = "careconnect.login.ip-max-failures=1000")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NoteAddendumApiIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-42";

    private record Login(String token, long userId) { }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AppUserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PatientService patients;

    private EncounterTestData data() {
        return new EncounterTestData(jdbc, patients);
    }

    private Login login(Role role) throws Exception {
        String name = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Long patientId = role == Role.PATIENT ? data().newPatient() : null;
        AppUser user = users.save(AppUser.create(name, encoder.encode(PASSWORD), "Dr " + name, name + "@example.org", role, patientId, false));
        String json = "{\"username\":\"" + name + "\",\"password\":\"" + PASSWORD + "\"}";
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Login("Bearer " + JsonPath.read(body, "$.accessToken"), user.getId());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mvc.perform(token == null ? request : request.header("Authorization", token));
    }

    private ResultActions add(String token, Object encounterId, String body) throws Exception {
        return send(post("/api/encounters/" + encounterId + "/note/addenda").contentType(MediaType.APPLICATION_JSON).content(body), token);
    }

    private ResultActions list(String token, Object encounterId) throws Exception {
        return send(get("/api/encounters/" + encounterId + "/note/addenda"), token);
    }

    private Ids signedNoteFor(Login doctor) throws Exception {
        Ids ids = data().openEncounterFor(doctor.userId());
        send(post("/api/encounters/" + ids.encounterId() + "/note").contentType(MediaType.APPLICATION_JSON)
            .content("{\"subjective\":\"Cough\"}"), doctor.token()).andExpect(status().isCreated());
        send(post("/api/encounters/" + ids.encounterId() + "/note/sign").contentType(MediaType.APPLICATION_JSON)
            .content("{\"version\":0}"), doctor.token()).andExpect(status().isOk());
        return ids;
    }

    @Test
    void aDoctorAddsAnAddendumAndANurseReadsTheList() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = signedNoteFor(doctor);

        add(doctor.token(), ids.encounterId(), "{\"body\":\"Culture negative\"}")
            .andExpect(status().isCreated())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().string("Location", "/api/encounters/" + ids.encounterId() + "/note/addenda"))
            .andExpect(jsonPath("$.addendumId").isNumber())
            .andExpect(jsonPath("$.patientId").value(ids.patientId()))
            .andExpect(jsonPath("$.authorId").value(doctor.userId()))
            .andExpect(jsonPath("$.body").value("Culture negative"));
        add(doctor.token(), ids.encounterId(), "{\"body\":\"Second\"}").andExpect(status().isCreated());

        list(login(Role.NURSE).token(), ids.encounterId())
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].body").value("Culture negative"))
            .andExpect(jsonPath("$[1].body").value("Second"));
    }

    @Test
    void anEmptyListIsReturnedForANoteWithoutAddenda() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = signedNoteFor(doctor);

        list(doctor.token(), ids.encounterId()).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void onlyTheAuthoringDoctorMayWriteAndOnlyDoctorsAndNursesMayRead() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = signedNoteFor(doctor);

        add(login(Role.DOCTOR).token(), ids.encounterId(), "{\"body\":\"x\"}").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        for (Role role : new Role[] {Role.NURSE, Role.RECEPTIONIST, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            add(login(role).token(), ids.encounterId(), "{\"body\":\"x\"}").andExpect(status().isForbidden());
        }
        for (Role role : new Role[] {Role.RECEPTIONIST, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            list(login(role).token(), ids.encounterId()).andExpect(status().isForbidden());
        }
        add(null, ids.encounterId(), "{\"body\":\"x\"}").andExpect(status().isUnauthorized());
        list(null, ids.encounterId()).andExpect(status().isUnauthorized());
        list(doctor.token(), ids.encounterId()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void badBodiesAreRefused() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = signedNoteFor(doctor);

        add(doctor.token(), ids.encounterId(), "{}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        add(doctor.token(), ids.encounterId(), "{\"body\":\"   \"}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        add(doctor.token(), ids.encounterId(), "{\"body\":\"" + "x".repeat(5001) + "\"}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        add(doctor.token(), ids.encounterId(), "not json").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void aDraftOrMissingNoteTakesNoAddendum() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids withoutNote = data().openEncounterFor(doctor.userId());
        Ids draft = data().openEncounterFor(doctor.userId());
        send(post("/api/encounters/" + draft.encounterId() + "/note").contentType(MediaType.APPLICATION_JSON)
            .content("{\"subjective\":\"Cough\"}"), doctor.token()).andExpect(status().isCreated());

        add(doctor.token(), withoutNote.encounterId(), "{\"body\":\"x\"}").andExpect(status().isNotFound());
        list(doctor.token(), withoutNote.encounterId()).andExpect(status().isNotFound());
        add(doctor.token(), draft.encounterId(), "{\"body\":\"x\"}").andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
    }
}