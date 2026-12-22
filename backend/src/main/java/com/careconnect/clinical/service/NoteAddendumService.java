package com.careconnect.clinical.service;

import java.util.List;

import com.careconnect.audit.domain.AuditAction;
import com.careconnect.audit.domain.AuditOutcome;
import com.careconnect.audit.service.AuditEntry;
import com.careconnect.audit.service.AuditService;
import com.careconnect.clinical.domain.ClinicalNote;
import com.careconnect.clinical.domain.NoteAddendum;
import com.careconnect.clinical.domain.NoteStatus;
import com.careconnect.clinical.repository.ClinicalNoteRepository;
import com.careconnect.clinical.repository.NoteAddendumRepository;
import com.careconnect.common.error.ApiException;
import com.careconnect.common.error.ErrorCode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NoteAddendumService {

    private final ClinicalNoteRepository notes;
    private final NoteAddendumRepository addenda;
    private final AuditService audit;

    public NoteAddendumService(ClinicalNoteRepository notes, NoteAddendumRepository addenda, AuditService audit) {
        this.notes = notes;
        this.addenda = addenda;
        this.audit = audit;
    }

    @Transactional
    public NoteAddendumView add(long actingUserId, long encounterId, String body) {
        ClinicalNote note = loadNote(encounterId);
        if (note.getAuthorId() != actingUserId) {
            throw new ApiException(ErrorCode.ACCESS_DENIED, "Only the author of the note can add an addendum.");
        }
        if (note.getStatus() != NoteStatus.SIGNED) {
            throw new ApiException(ErrorCode.BUSINESS_RULE_VIOLATION,
                "Only a signed note takes an addendum. Edit the draft instead.");
        }
        NoteAddendum addendum;
        try {
            addendum = NoteAddendum.create(note.getId(), note.getPatientId(), actingUserId, body);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "Invalid addendum: " + e.getMessage() + ".");
        }
        NoteAddendum saved = addenda.saveAndFlush(addendum);
        audit.record(AuditEntry.of(AuditAction.NOTE_ADDENDUM_ADDED, AuditOutcome.SUCCESS)
            .on("NOTE_ADDENDUM", saved.getId())
            .patient(saved.getPatientId())
            .detail("noteId", note.getId())
            .detail("encounterId", encounterId));
        return NoteAddendumView.from(saved);
    }

    @Transactional
    public List<NoteAddendumView> list(long encounterId) {
        ClinicalNote note = loadNote(encounterId);
        List<NoteAddendumView> views = addenda.findByNoteIdOrderByCreatedAtAscIdAsc(note.getId()).stream()
            .map(NoteAddendumView::from).toList();
        audit.record(AuditEntry.of(AuditAction.NOTE_ADDENDA_VIEWED, AuditOutcome.SUCCESS)
            .on("CLINICAL_NOTE", note.getId())
            .patient(note.getPatientId())
            .detail("encounterId", encounterId)
            .detail("count", views.size()));
        return views;
    }

    private ClinicalNote loadNote(long encounterId) {
        return notes.findByEncounterId(encounterId)
            .orElseThrow(() -> new ApiException(ErrorCode.RESOURCE_NOT_FOUND, "Note not found."));
    }
}