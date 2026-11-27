CREATE TABLE appointment (
    appointment_id   BIGSERIAL PRIMARY KEY,
    patient_id       BIGINT       NOT NULL REFERENCES patient (patient_id),
    provider_id      BIGINT       NOT NULL REFERENCES app_user (user_id),
    slot_start       TIMESTAMPTZ  NOT NULL,
    slot_end         TIMESTAMPTZ  NOT NULL,
    reason           VARCHAR(255),
    status           VARCHAR(20)  NOT NULL DEFAULT 'BOOKED',
    booked_by        BIGINT       NOT NULL REFERENCES app_user (user_id),
    version          BIGINT       NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_appointment_status CHECK (
        status IN ('BOOKED', 'RESCHEDULED', 'CANCELLED', 'CHECKED_IN', 'NO_SHOW', 'COMPLETED')),
    CONSTRAINT ck_appointment_order CHECK (slot_end > slot_start),
    CONSTRAINT ck_appointment_reason CHECK (reason IS NULL OR btrim(reason) <> ''),
    CONSTRAINT ex_appointment_no_overlap EXCLUDE USING gist (
        provider_id WITH =, tstzrange(slot_start, slot_end, '[)') WITH &&)
        WHERE (status NOT IN ('CANCELLED', 'NO_SHOW'))
);

CREATE INDEX ix_appointment_provider_start ON appointment (provider_id, slot_start);
CREATE INDEX ix_appointment_patient_start ON appointment (patient_id, slot_start);
