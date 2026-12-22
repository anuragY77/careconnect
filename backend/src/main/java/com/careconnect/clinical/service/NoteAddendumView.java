package com.careconnect.clinical.service;

import java.time.Instant;

import com.careconnect.clinical.domain.NoteAddendum;

public record NoteAddendumView(long addendumId, long noteId, long patientId, long authorId, String body,
                               Instant createdAt) {

    static NoteAddendumView from(NoteAddendum a) {
        return new NoteAddendumView(a.getId(), a.getNoteId(), a.getPatientId(), a.getAuthorId(), a.getBody(),
            a.getCreatedAt());
    }
}