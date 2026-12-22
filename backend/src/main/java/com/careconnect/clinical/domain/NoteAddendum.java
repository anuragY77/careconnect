package com.careconnect.clinical.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "note_addendum")
public class NoteAddendum {

    public static final int MAX_BODY_LENGTH = 5000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "addendum_id")
    private Long id;

    @Column(name = "note_id", nullable = false, updatable = false)
    private Long noteId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private Long patientId;

    @Column(name = "author_id", nullable = false, updatable = false)
    private Long authorId;

    @Column(name = "body", nullable = false, updatable = false, length = MAX_BODY_LENGTH)
    private String body;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected NoteAddendum() {
    }

    public static NoteAddendum create(long noteId, long patientId, long authorId, String body) {
        if (body == null) {
            throw new IllegalArgumentException("body is required");
        }
        if (body.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException("body contains a character that cannot be stored");
        }
        String trimmed = body.strip();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("body is required");
        }
        if (trimmed.length() > MAX_BODY_LENGTH) {
            throw new IllegalArgumentException("body can have at most " + MAX_BODY_LENGTH + " characters");
        }
        NoteAddendum a = new NoteAddendum();
        a.noteId = noteId;
        a.patientId = patientId;
        a.authorId = authorId;
        a.body = trimmed;
        return a;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getNoteId() { return noteId; }
    public Long getPatientId() { return patientId; }
    public Long getAuthorId() { return authorId; }
    public String getBody() { return body; }
    public Instant getCreatedAt() { return createdAt; }
}