package com.careconnect.clinical.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.List;
import java.util.Map;

import com.careconnect.TestcontainersConfiguration;
import com.careconnect.clinical.EncounterTestData;
import com.careconnect.clinical.EncounterTestData.Ids;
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
class NoteAddendumServiceIntegrationTest {

    @Autowired
    private NoteAddendumService service;

    @Autowired
    private ClinicalNoteService notes;

    @Autowired
    private PatientService patients;

    @Autowired
    private JdbcTemplate jdbc;

    private EncounterTestData data() {
        return new EncounterTestData(jdbc, patients);
    }

    private Ids signedNote() {
        Ids ids = data().openEncounter();
        ClinicalNoteView draft = notes.createDraft(ids.doctorId(), ids.encounterId(),
            new NoteContent("Cough", null, "URTI", "Fluids"));
        notes.sign(ids.doctorId(), ids.encounterId(), draft.version());
        return ids;
    }

    private static void assertCode(Throwable thrown, ErrorCode expected) {
        assertThat(thrown).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    @Test
    void theAuthorAddsAnAddendumToASignedNote() {
        Ids ids = signedNote();

        NoteAddendumView view = service.add(ids.doctorId(), ids.encounterId(), "  Culture negative  ");

        assertThat(view.addendumId()).isPositive();
        assertThat(view.noteId()).isEqualTo(notes.get(ids.encounterId()).noteId());
        assertThat(view.patientId()).isEqualTo(ids.patientId());
        assertThat(view.authorId()).isEqualTo(ids.doctorId());
        assertThat(view.body()).isEqualTo("Culture negative");
        assertThat(view.createdAt()).isNotNull();
    }

    @Test
    void anAddendumLeavesTheSignedNoteUntouched() {
        Ids ids = signedNote();
        ClinicalNoteView before = notes.get(ids.encounterId());

        service.add(ids.doctorId(), ids.encounterId(), "Extra");

        ClinicalNoteView after = notes.get(ids.encounterId());
        assertThat(after).isEqualTo(before);
    }

    @Test
    void anAddendumStillWorksAfterTheEncounterIsClosed() {
        Ids ids = signedNote();
        jdbc.update("update encounter set status = 'CLOSED', closed_at = now() + interval '1 hour' where encounter_id = ?",
            ids.encounterId());

        NoteAddendumView view = service.add(ids.doctorId(), ids.encounterId(), "Late result");

        assertThat(view.body()).isEqualTo("Late result");
    }

    @Test
    void addingIsAuditedWithIdentifiersAndNoText() {
        Ids ids = signedNote();

        NoteAddendumView view = service.add(ids.doctorId(), ids.encounterId(), "Zzz-Secret-Result");

        Map<String, Object> event = jdbc.queryForMap("select outcome, resource_type, patient_id, "
            + "details ->> 'encounterId' as encounter, details::text as details from audit_event "
            + "where action = 'NOTE_ADDENDUM_ADDED' and resource_id = ?", String.valueOf(view.addendumId()));
        assertThat(event).containsEntry("outcome", "SUCCESS").containsEntry("resource_type", "NOTE_ADDENDUM")
            .containsEntry("patient_id", ids.patientId()).containsEntry("encounter", String.valueOf(ids.encounterId()));
        assertThat((String) event.get("details")).doesNotContain("Secret");
    }

    @Test
    void aDraftNoteTakesNoAddendum() {
        Ids ids = data().openEncounter();
        notes.createDraft(ids.doctorId(), ids.encounterId(), new NoteContent("Cough", null, null, null));

        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "Too early")),
            ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void onlyTheAuthorMayAddAndAMissingNoteIsNotFound() {
        EncounterTestData data = data();
        Ids ids = signedNote();
        Ids withoutNote = data.openEncounter();
        long otherDoctor = data.newUser("DOCTOR");

        assertCode(catchThrowable(() -> service.add(otherDoctor, ids.encounterId(), "Not mine")), ErrorCode.ACCESS_DENIED);
        assertCode(catchThrowable(() -> service.add(withoutNote.doctorId(), withoutNote.encounterId(), "x")),
            ErrorCode.RESOURCE_NOT_FOUND);
        assertCode(catchThrowable(() -> service.add(ids.doctorId(), 999_999_999L, "x")), ErrorCode.RESOURCE_NOT_FOUND);
        assertThat(service.list(ids.encounterId())).isEmpty();
    }

    @Test
    void textThatCannotBeStoredIsRefused() {
        Ids ids = signedNote();

        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "   ")), ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "x".repeat(5001))),
            ErrorCode.VALIDATION_FAILED);
        assertCode(catchThrowable(() -> service.add(ids.doctorId(), ids.encounterId(), "bad\u0000text")),
            ErrorCode.VALIDATION_FAILED);
        assertThat(service.list(ids.encounterId())).isEmpty();
    }

    @Test
    void addendaAreListedOldestFirstAndTheReadIsAudited() {
        Ids ids = signedNote();
        service.add(ids.doctorId(), ids.encounterId(), "First");
        service.add(ids.doctorId(), ids.encounterId(), "Second");
        service.add(ids.doctorId(), ids.encounterId(), "Third");

        List<NoteAddendumView> listed = service.list(ids.encounterId());

        assertThat(listed).extracting(NoteAddendumView::body).containsExactly("First", "Second", "Third");
        Map<String, Object> event = jdbc.queryForMap("select patient_id, details ->> 'count' as count from audit_event "
            + "where action = 'NOTE_ADDENDA_VIEWED' and patient_id = ?", ids.patientId());
        assertThat(event).containsEntry("count", "3");
    }
}