package com.careconnect.clinical.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "encounter_diagnosis")
public class Diagnosis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "diagnosis_id")
    private Long id;

    @Column(name = "encounter_id", nullable = false, updatable = false)
    private Long encounterId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private Long patientId;

    @Column(name = "icd10_code", nullable = false, updatable = false, length = 10)
    private String icd10Code;

    @Column(name = "description", nullable = false, updatable = false, length = 200)
    private String description;

    @Column(name = "is_primary", nullable = false, updatable = false)
    private boolean primaryDiagnosis;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DiagnosisStatus status;

    @Column(name = "recorded_by", nullable = false, updatable = false)
    private Long recordedBy;

    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;

    @Column(name = "removed_by")
    private Long removedBy;

    @Column(name = "removed_at")
    private Instant removedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected Diagnosis() {
    }

    public static Diagnosis record(long encounterId, long patientId, String icd10Code, String description,
                                   boolean primary, long recordedBy) {
        if (icd10Code == null || icd10Code.isBlank()) {
            throw new IllegalArgumentException("icd10Code is required");
        }
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description is required");
        }
        Diagnosis d = new Diagnosis();
        d.encounterId = encounterId;
        d.patientId = patientId;
        d.icd10Code = icd10Code;
        d.description = description;
        d.primaryDiagnosis = primary;
        d.status = DiagnosisStatus.ACTIVE;
        d.recordedBy = recordedBy;
        return d;
    }

    public void remove(long userId, Instant at) {
        if (status != DiagnosisStatus.ACTIVE) {
            throw new IllegalStateException("only an active diagnosis can be removed");
        }
        this.status = DiagnosisStatus.REMOVED;
        this.removedBy = userId;
        this.removedAt = at;
    }

    @PrePersist
    void onCreate() {
        this.recordedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public Long getId() { return id; }
    public Long getEncounterId() { return encounterId; }
    public Long getPatientId() { return patientId; }
    public String getIcd10Code() { return icd10Code; }
    public String getDescription() { return description; }
    public boolean isPrimaryDiagnosis() { return primaryDiagnosis; }
    public DiagnosisStatus getStatus() { return status; }
    public Long getRecordedBy() { return recordedBy; }
    public Instant getRecordedAt() { return recordedAt; }
    public Long getRemovedBy() { return removedBy; }
    public Instant getRemovedAt() { return removedAt; }
    public long getVersion() { return version; }
}