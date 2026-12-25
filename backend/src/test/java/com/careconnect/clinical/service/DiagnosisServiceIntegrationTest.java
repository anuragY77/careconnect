package com.careconnect.clinical.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.clinical.EncounterTestData;
import com.careconnect.clinical.EncounterTestData.Ids;
import com.careconnect.clinical.domain.DiagnosisStatus;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;
import com.careconnect.patient.service.PatientService;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DiagnosisServiceIntegrationTest {

    @Autowired
    private DiagnosisService service;

    @Autowired
    private PatientService patients;

    @Autowired
    private JdbcTemplate jdbc;

    private EncounterTestData data() {
        return new EncounterTestData(jdbc, patients);
    }

    private static void assertCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    @Test
    void theProviderRecordsADiagnosisFromTheCodeList() {
        Ids ids = data().openEncounter();

        DiagnosisView view = service.add(ids.doctorId(), ids.encounterId(), " i10 ", true);

        assertThat(view.diagnosisId()).isPositive();
        assertThat(view.encounterId()).isEqualTo(ids.encounterId());
        assertThat(view.patientId()).isEqualTo(ids.patientId());
        assertThat(view.icd10Code()).isEqualTo("I10");
        assertThat(view.description()).isEqualTo("Essential (primary) hypertension");
        assertThat(view.primary()).isTrue();
        assertThat(view.status()).isEqualTo(DiagnosisStatus.ACTIVE);
        assertThat(view.recordedBy()).isEqualTo(ids.doctorId());
        assertThat(view.recordedAt()).isNotNull();
        assertThat(view.removedAt()).isNull();
        assertThat(view.version()).isZero();
    }

    @Test
    void addingIsAuditedWithIdentifiersAndNoCode() {
        Ids ids = data().openEncounter();

        DiagnosisView view = service.add(ids.doctorId(), ids.encounterId(), "E11.9", false);

        Map<String, Object> event = jdbc.queryForMap("select outcome, resource_type, patient_id, "
            + "details ->> 'encounterId' as encounter, details::text as details from audit_event "
            + "where action = 'DIAGNOSIS_ADDED' and resource_id = ?", String.valueOf(view.diagnosisId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("resource_type", "DIAGNOSIS")
            .containsEntry("patient_id", ids.patientId()).containsEntry("encounter", String.valueOf(ids.encounterId()));
        assertThat((String) event.get("details")).doesNotContain("E11");
    }

    @Test
    void onlyTheProviderOfTheEncounterMayChangeItsDiagnoses() {
        EncounterTestData data = data();
        Ids ids = data.openEncounter();
        long otherDoctor = data.newUser("DOCTOR");
        DiagnosisView existing = service.add(ids.doctorId(), ids.encounterId(), "I10", false);

        assertCode(catchThrowable(() -> service.add(otherDoctor, ids.encounterId(), "E11.9", false)), ErrorCode.ACCESS_DENIED);
        assertCode(catchThrowable(() -> service.remove(otherDoctor, ids.encounterId(), existing.diagnosisId(), 0)),
            ErrorCode.ACCESS_DENIED);
        assertThat(service.list(ids.encounterId())).hasSize(1);
    }

    @Test
    void anUnknownOrBlankCodeIsRefused() {
        Ids ids = data().openEncounter();

        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "Z99.99", false)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "  ", false)), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), null, false)), ErrorCode.VALIDATION_FAILED);
        assertThat(service.list(ids.encounterId())).isEmpty();
    }

    @Test
    void aCodeCannotBeRecordedTwiceWhileActive() {
        Ids ids = data().openEncounter();
        service.add(ids.doctorId(), ids.encounterId(), "I10", false);

        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "i10", false)), ErrorCode.CONFLICT);
    }

    @Test
    void thereIsOnlyOnePrimaryButManySecondaryDiagnoses() {
        Ids ids = data().openEncounter();
        service.add(ids.doctorId(), ids.encounterId(), "I10", true);

        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "E11.9", true)), ErrorCode.CONFLICT);
        service.add(ids.doctorId(), ids.encounterId(), "E11.9", false);
        service.add(ids.doctorId(), ids.encounterId(), "J06.9", false);

        assertThat(service.list(ids.encounterId())).hasSize(3);
    }

    @Test
    void aClosedEncounterTakesNoChanges() {
        Ids ids = data().openEncounter();
        DiagnosisView existing = service.add(ids.doctorId(), ids.encounterId(), "I10", false);
        jdbc.update("update encounter set status = 'CLOSED', closed_at = now() + interval '1 hour' where encounter_id = ?",
            ids.encounterId());

        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "E11.9", false)),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertCode(catchThrowable(() -> service.remove(ids.doctorId(), ids.encounterId(), existing.diagnosisId(), 0)),
            ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void removingKeepsTheRowAndFreesTheCode() {
        Ids ids = data().openEncounter();
        DiagnosisView added = service.add(ids.doctorId(), ids.encounterId(), "I10", true);

        DiagnosisView removed = service.remove(ids.doctorId(), ids.encounterId(), added.diagnosisId(), added.version());

        assertThat(removed.status()).isEqualTo(DiagnosisStatus.REMOVED);
        assertThat(removed.removedBy()).isEqualTo(ids.doctorId());
        assertThat(removed.removedAt()).isNotNull();
        assertThat(removed.version()).isEqualTo(added.version() + 1);
        DiagnosisView again = service.add(ids.doctorId(), ids.encounterId(), "I10", true);
        assertThat(again.diagnosisId()).isNotEqualTo(added.diagnosisId());
        assertThat(service.list(ids.encounterId())).extracting(DiagnosisView::status)
            .containsExactly(DiagnosisStatus.REMOVED, DiagnosisStatus.ACTIVE);
    }

    @Test
    void removingIsAudited() {
        Ids ids = data().openEncounter();
        DiagnosisView added = service.add(ids.doctorId(), ids.encounterId(), "I10", false);

        service.remove(ids.doctorId(), ids.encounterId(), added.diagnosisId(), added.version());

        assertThat(jdbc.queryForObject("select count(*) from audit_event where action = 'DIAGNOSIS_REMOVED' "
            + "and resource_id = ? and patient_id = ?", Integer.class, String.valueOf(added.diagnosisId()),
            ids.patientId())).isEqualTo(1);
    }

    @Test
    void aStaleVersionAlreadyRemovedOrForeignDiagnosisIsRefused() {
        EncounterTestData data = data();
        Ids ids = data.openEncounter();
        Ids other = data.openEncounter();
        DiagnosisView added = service.add(ids.doctorId(), ids.encounterId(), "I10", false);
        DiagnosisView foreign = service.add(other.doctorId(), other.encounterId(), "I10", false);

        assertCode(catchThrowable(() -> service.remove(ids.doctorId(), ids.encounterId(), added.diagnosisId(), 5)),
            ErrorCode.OPTIMISTIC_LOCK_CONFLICT);
        assertCode(catchThrowable(() -> service.remove(ids.doctorId(), ids.encounterId(), foreign.diagnosisId(), 0)),
            ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(catchThrowable(() -> service.remove(ids.doctorId(), ids.encounterId(), 999_999_999L, 0)),
            ErrorCode.RESOURCE_NOT_FOUND);
        DiagnosisView removed = service.remove(ids.doctorId(), ids.encounterId(), added.diagnosisId(), added.version());
        assertCode(catchThrowable(() -> service.remove(ids.doctorId(), ids.encounterId(), added.diagnosisId(), removed.version())),
            ErrorCode.BUSINESS_RULE_VIOLATION);
        assertThat(service.list(other.encounterId())).extracting(DiagnosisView::status).containsExactly(DiagnosisStatus.ACTIVE);
    }

    @Test
    void listingShowsEverythingOldestFirstAndIsAudited() {
        Ids ids = data().openEncounter();
        service.add(ids.doctorId(), ids.encounterId(), "I10", true);
        service.add(ids.doctorId(), ids.encounterId(), "E11.9", false);
        service.add(ids.doctorId(), ids.encounterId(), "J06.9", false);

        List<DiagnosisView> listed = service.list(ids.encounterId());

        assertThat(listed).extracting(DiagnosisView::icd10Code).containsExactly("I10", "E11.9", "J06.9");
        Map<String, Object> event = jdbc.queryForMap("select details ->> 'count' as count from audit_event "
            + "where action = 'DIAGNOSES_VIEWED' and resource_id = ?", String.valueOf(ids.encounterId()));
        assertThat(event).containsEntry("count", "3");
        assertCode(catchThrowable(() -> service.list(999_999_999L)), ErrorCode.RESOURCE_NOT_FOUND);
    }

    @Test
    void simultaneousAddsOfTheSameCodeLetExactlyOneWin() throws Exception {
        Ids ids = data().openEncounter();
        int contenders = 5;

        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < contenders; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        service.add(ids.doctorId(), ids.encounterId(), "I10", true);
                        return "ADDED";
                    } catch (ApiException e) {
                        return e.getErrorCode().name();
                    } catch (Exception e) {
                        return e.toString();
                    }
                }));
            }
            ready.await(10, TimeUnit.SECONDS);
            go.countDown();
            List<String> outcomes = new ArrayList<>();
            for (Future<String> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(outcomes).filteredOn("ADDED"::equals).hasSize(1);
            assertThat(outcomes).filteredOn(o -> !o.equals("ADDED")).hasSize(contenders - 1).containsOnly("CONFLICT");
            assertThat(service.list(ids.encounterId())).hasSize(1);
        } finally {
            pool.shutdownNow();
        }
    }
}