ALTER TABLE appointment
    ADD CONSTRAINT uq_appointment_identity UNIQUE (appointment_id, patient_id, provider_id);

CREATE TABLE encounter (
    encounter_id   BIGSERIAL PRIMARY KEY,
    appointment_id BIGINT       NOT NULL,
    patient_id     BIGINT       NOT NULL REFERENCES patient (patient_id),
    provider_id    BIGINT       NOT NULL REFERENCES app_user (user_id),
    status         VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    opened_by      BIGINT       NOT NULL REFERENCES app_user (user_id),
    opened_at      TIMESTAMPTZ  NOT NULL,
    closed_at      TIMESTAMPTZ,
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_encounter_appointment UNIQUE (appointment_id),
    CONSTRAINT fk_encounter_appointment FOREIGN KEY (appointment_id, patient_id, provider_id)
        REFERENCES appointment (appointment_id, patient_id, provider_id),
    CONSTRAINT ck_encounter_status CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_encounter_closed CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL)),
    CONSTRAINT ck_encounter_order CHECK (closed_at IS NULL OR closed_at >= opened_at)
);

CREATE INDEX ix_encounter_patient_opened ON encounter (patient_id, opened_at);
CREATE INDEX ix_encounter_provider_opened ON encounter (provider_id, opened_at);