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
class DiagnosisApiIntegrationTest {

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
        return send(post("/api/encounters/" + encounterId + "/diagnoses").contentType(MediaType.APPLICATION_JSON).content(body), token);
    }

    private ResultActions remove(String token, Object encounterId, Object diagnosisId, String body) throws Exception {
        return send(post("/api/encounters/" + encounterId + "/diagnoses/" + diagnosisId + "/remove")
            .contentType(MediaType.APPLICATION_JSON).content(body), token);
    }

    private ResultActions list(String token, Object encounterId) throws Exception {
        return send(get("/api/encounters/" + encounterId + "/diagnoses"), token);
    }

    @Test
    void aDoctorRecordsAndRemovesADiagnosisAndANurseReadsTheList() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = data().openEncounterFor(doctor.userId());

        String body = add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"i10\",\"primary\":true}")
            .andExpect(status().isCreated())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().string("Location", "/api/encounters/" + ids.encounterId() + "/diagnoses"))
            .andExpect(jsonPath("$.icd10Code").value("I10"))
            .andExpect(jsonPath("$.description").value("Essential (primary) hypertension"))
            .andExpect(jsonPath("$.primary").value(true))
            .andExpect(jsonPath("$.status").value("ACTIVE"))
            .andExpect(jsonPath("$.patientId").value(ids.patientId()))
            .andExpect(jsonPath("$.recordedBy").value(doctor.userId()))
            .andReturn().getResponse().getContentAsString();
        int diagnosisId = JsonPath.read(body, "$.diagnosisId");
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"E11.9\"}")
            .andExpect(status().isCreated()).andExpect(jsonPath("$.primary").value(false));

        list(login(Role.NURSE).token(), ids.encounterId())
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].icd10Code").value("I10"))
            .andExpect(jsonPath("$[1].icd10Code").value("E11.9"));

        remove(doctor.token(), ids.encounterId(), diagnosisId, "{\"version\":0}")
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REMOVED"))
            .andExpect(jsonPath("$.removedBy").value(doctor.userId()))
            .andExpect(jsonPath("$.version").value(1));
        list(doctor.token(), ids.encounterId()).andExpect(jsonPath("$[0].status").value("REMOVED"));
    }

    @Test
    void onlyTheProvidingDoctorMayWriteAndOnlyDoctorsAndNursesMayRead() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = data().openEncounterFor(doctor.userId());
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"I10\"}").andExpect(status().isCreated());

        add(login(Role.DOCTOR).token(), ids.encounterId(), "{\"icd10Code\":\"E11.9\"}").andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        remove(login(Role.DOCTOR).token(), ids.encounterId(), 1, "{\"version\":0}").andExpect(status().isForbidden());
        for (Role role : new Role[] {Role.NURSE, Role.RECEPTIONIST, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            add(login(role).token(), ids.encounterId(), "{\"icd10Code\":\"E11.9\"}").andExpect(status().isForbidden());
            remove(login(role).token(), ids.encounterId(), 1, "{\"version\":0}").andExpect(status().isForbidden());
        }
        for (Role role : new Role[] {Role.RECEPTIONIST, Role.PHARMACIST, Role.LAB_TECHNICIAN, Role.ADMIN, Role.PATIENT}) {
            list(login(role).token(), ids.encounterId()).andExpect(status().isForbidden());
        }
        add(null, ids.encounterId(), "{\"icd10Code\":\"I10\"}").andExpect(status().isUnauthorized());
        remove(null, ids.encounterId(), 1, "{\"version\":0}").andExpect(status().isUnauthorized());
        list(null, ids.encounterId()).andExpect(status().isUnauthorized());
        list(doctor.token(), ids.encounterId()).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void badBodiesAndUnknownCodesAreRefused() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = data().openEncounterFor(doctor.userId());

        add(doctor.token(), ids.encounterId(), "{}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"   \"}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"I10I10I10I10I10\"}").andExpect(status().isBadRequest());
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"Z99.99\"}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        add(doctor.token(), ids.encounterId(), "not json").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        remove(doctor.token(), ids.encounterId(), 1, "{}").andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void duplicatesSecondPrimariesAndStaleVersionsAreConflicts() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = data().openEncounterFor(doctor.userId());
        String body = add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"I10\",\"primary\":true}")
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int diagnosisId = JsonPath.read(body, "$.diagnosisId");

        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"I10\"}").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"E11.9\",\"primary\":true}").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        remove(doctor.token(), ids.encounterId(), diagnosisId, "{\"version\":7}").andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("OPTIMISTIC_LOCK_CONFLICT"));
    }

    @Test
    void missingAndAlreadyRemovedDiagnosesAndClosedEncountersAreRefused() throws Exception {
        Login doctor = login(Role.DOCTOR);
        Ids ids = data().openEncounterFor(doctor.userId());
        String body = add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"I10\"}")
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int diagnosisId = JsonPath.read(body, "$.diagnosisId");

        add(doctor.token(), 999_999_999L, "{\"icd10Code\":\"I10\"}").andExpect(status().isNotFound());
        list(doctor.token(), 999_999_999L).andExpect(status().isNotFound());
        remove(doctor.token(), ids.encounterId(), 999_999_999L, "{\"version\":0}").andExpect(status().isNotFound());
        remove(doctor.token(), ids.encounterId(), diagnosisId, "{\"version\":0}").andExpect(status().isOk());
        remove(doctor.token(), ids.encounterId(), diagnosisId, "{\"version\":1}").andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        jdbc.update("update encounter set status = 'CLOSED', closed_at = now() + interval '1 hour' where encounter_id = ?",
            ids.encounterId());
        add(doctor.token(), ids.encounterId(), "{\"icd10Code\":\"E11.9\"}").andExpect(status().isUnprocessableEntity());
    }
}