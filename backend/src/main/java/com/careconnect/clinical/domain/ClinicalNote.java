package com.careconnect.clinical.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "clinical_note")
public class ClinicalNote {

    public static final int MAX_SECTION_LENGTH = 10000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "note_id")
    private Long id;

    @Column(name = "encounter_id", nullable = false, updatable = false)
    private Long encounterId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private Long patientId;

    @Column(name = "author_id", nullable = false, updatable = false)
    private Long authorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private NoteStatus status;

    @Column(name = "subjective", length = MAX_SECTION_LENGTH)
    private String subjective;

    @Column(name = "objective", length = MAX_SECTION_LENGTH)
    private String objective;

    @Column(name = "assessment", length = MAX_SECTION_LENGTH)
    private String assessment;

    @Column(name = "plan", length = MAX_SECTION_LENGTH)
    private String plan;

    @Column(name = "signed_at")
    private Instant signedAt;

    @Column(name = "signed_by")
    private Long signedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ClinicalNote() {
    }

    public static ClinicalNote draft(long encounterId, long patientId, long authorId, String subjective,
                                     String objective, String assessment, String plan) {
        ClinicalNote n = new ClinicalNote();
        n.encounterId = encounterId;
        n.patientId = patientId;
        n.authorId = authorId;
        n.status = NoteStatus.DRAFT;
        n.applySections(subjective, objective, assessment, plan);
        return n;
    }

    public void edit(String subjective, String objective, String assessment, String plan) {
        if (status != NoteStatus.DRAFT) {
            throw new IllegalStateException("only a draft note can be edited");
        }
        applySections(subjective, objective, assessment, plan);
    }

    public boolean isEmpty() {
        return subjective == null && objective == null && assessment == null && plan == null;
    }

    public void sign(long signerId, Instant at) {
        if (status != NoteStatus.DRAFT) {
            throw new IllegalStateException("only a draft note can be signed");
        }
        if (authorId == null || authorId != signerId) {
            throw new IllegalStateException("only the author can sign the note");
        }
        if (isEmpty()) {
            throw new IllegalStateException("an empty note cannot be signed");
        }
        this.status = NoteStatus.SIGNED;
        this.signedAt = at;
        this.signedBy = signerId;
    }

    private void applySections(String subjective, String objective, String assessment, String plan) {
        String cleanSubjective = clean("subjective", subjective);
        String cleanObjective = clean("objective", objective);
        String cleanAssessment = clean("assessment", assessment);
        String cleanPlan = clean("plan", plan);
        this.subjective = cleanSubjective;
        this.objective = cleanObjective;
        this.assessment = cleanAssessment;
        this.plan = cleanPlan;
    }

    private static String clean(String name, String text) {
        if (text == null) {
            return null;
        }
        if (text.indexOf('\u0000') >= 0) {
            throw new IllegalArgumentException(name + " contains a character that cannot be stored");
        }
        String trimmed = text.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_SECTION_LENGTH) {
            throw new IllegalArgumentException(name + " can have at most " + MAX_SECTION_LENGTH + " characters");
        }
        return trimmed;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getEncounterId() { return encounterId; }
    public Long getPatientId() { return patientId; }
    public Long getAuthorId() { return authorId; }
    public NoteStatus getStatus() { return status; }
    public String getSubjective() { return subjective; }
    public String getObjective() { return objective; }
    public String getAssessment() { return assessment; }
    public String getPlan() { return plan; }
    public Instant getSignedAt() { return signedAt; }
    public Long getSignedBy() { return signedBy; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}