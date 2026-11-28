package com.careconnect.scheduling.domain;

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
@Table(name = "appointment")
public class Appointment {

    public static final int MAX_REASON_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "appointment_id")
    private Long id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private Long patientId;

    @Column(name = "provider_id", nullable = false, updatable = false)
    private Long providerId;

    @Column(name = "slot_start", nullable = false)
    private Instant slotStart;

    @Column(name = "slot_end", nullable = false)
    private Instant slotEnd;

    @Column(name = "reason", length = MAX_REASON_LENGTH)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AppointmentStatus status;

    @Column(name = "booked_by", nullable = false, updatable = false)
    private Long bookedBy;

    @Column(name = "cancelled_reason", length = MAX_REASON_LENGTH)
    private String cancelledReason;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancelled_by")
    private Long cancelledBy;

    @Column(name = "late_cancellation", nullable = false)
    private boolean lateCancellation;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Appointment() {
    }

    public static Appointment book(long patientId, long providerId, Instant slotStart, Instant slotEnd, String reason,
                                   long bookedBy) {
        requireSlot(slotStart, slotEnd);
        String cleaned = reason == null ? null : reason.trim();
        if (cleaned != null && cleaned.isEmpty()) {
            cleaned = null;
        }
        if (cleaned != null && cleaned.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("reason too long");
        }
        Appointment a = new Appointment();
        a.patientId = patientId;
        a.providerId = providerId;
        a.slotStart = slotStart;
        a.slotEnd = slotEnd;
        a.reason = cleaned;
        a.status = AppointmentStatus.BOOKED;
        a.bookedBy = bookedBy;
        return a;
    }

    public void cancel(String cancelReason, Instant at, long by, boolean late) {
        requireBooked();
        String cleaned = cancelReason == null ? null : cancelReason.trim();
        if (cleaned == null || cleaned.isEmpty()) {
            throw new IllegalArgumentException("a cancellation reason is required");
        }
        if (cleaned.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("reason too long");
        }
        if (at == null) {
            throw new IllegalArgumentException("cancellation time is required");
        }
        this.status = AppointmentStatus.CANCELLED;
        this.cancelledReason = cleaned;
        this.cancelledAt = at;
        this.cancelledBy = by;
        this.lateCancellation = late;
    }

    public void checkIn() {
        requireBooked();
        this.status = AppointmentStatus.CHECKED_IN;
    }

    public void moveTo(Instant newStart, Instant newEnd) {
        requireBooked();
        requireSlot(newStart, newEnd);
        this.slotStart = newStart;
        this.slotEnd = newEnd;
    }

    private void requireBooked() {
        if (status != AppointmentStatus.BOOKED) {
            throw new IllegalStateException("only a booked appointment can change");
        }
    }

    private static void requireSlot(Instant start, Instant end) {
        if (start == null || end == null || !end.isAfter(start)) {
            throw new IllegalArgumentException("slot end must be after slot start");
        }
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
    public Long getPatientId() { return patientId; }
    public Long getProviderId() { return providerId; }
    public Instant getSlotStart() { return slotStart; }
    public Instant getSlotEnd() { return slotEnd; }
    public String getReason() { return reason; }
    public AppointmentStatus getStatus() { return status; }
    public Long getBookedBy() { return bookedBy; }
    public String getCancelledReason() { return cancelledReason; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Long getCancelledBy() { return cancelledBy; }
    public boolean isLateCancellation() { return lateCancellation; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}