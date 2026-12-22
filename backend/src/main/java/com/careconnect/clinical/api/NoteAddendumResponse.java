package com.careconnect.clinical.api;

import java.time.Instant;

import com.careconnect.clinical.service.NoteAddendumView;

public record NoteAddendumResponse(long addendumId, long noteId, long patientId, long authorId, String body,
                                   Instant createdAt) {

    static NoteAddendumResponse from(NoteAddendumView v) {
        return new NoteAddendumResponse(v.addendumId(), v.noteId(), v.patientId(), v.authorId(), v.body(),
            v.createdAt());
    }
}