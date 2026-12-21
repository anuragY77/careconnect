CREATE TABLE clinical_note (
    note_id      BIGSERIAL PRIMARY KEY,
    encounter_id BIGINT       NOT NULL,
    patient_id   BIGINT       NOT NULL,
    author_id    BIGINT       NOT NULL REFERENCES app_user (user_id),
    status       VARCHAR(20)  NOT NULL DEFAULT 'DRAFT',
    subjective   TEXT,
    objective    TEXT,
    assessment   TEXT,
    plan         TEXT,
    signed_at    TIMESTAMPTZ,
    signed_by    BIGINT REFERENCES app_user (user_id),
    version      BIGINT       NOT NULL DEFAULT 0,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_clinical_note_encounter UNIQUE (encounter_id),
    CONSTRAINT fk_clinical_note_encounter FOREIGN KEY (encounter_id, patient_id)
        REFERENCES encounter (encounter_id, patient_id),
    CONSTRAINT ck_clinical_note_status CHECK (status IN ('DRAFT', 'SIGNED')),
    CONSTRAINT ck_clinical_note_signed CHECK (
        (status = 'SIGNED' AND signed_at IS NOT NULL AND signed_by IS NOT NULL)
        OR (status = 'DRAFT' AND signed_at IS NULL AND signed_by IS NULL)),
    CONSTRAINT ck_clinical_note_subjective CHECK (subjective IS NULL OR (btrim(subjective) <> '' AND char_length(subjective) <= 10000)),
    CONSTRAINT ck_clinical_note_objective CHECK (objective IS NULL OR (btrim(objective) <> '' AND char_length(objective) <= 10000)),
    CONSTRAINT ck_clinical_note_assessment CHECK (assessment IS NULL OR (btrim(assessment) <> '' AND char_length(assessment) <= 10000)),
    CONSTRAINT ck_clinical_note_plan CHECK (plan IS NULL OR (btrim(plan) <> '' AND char_length(plan) <= 10000))
);

CREATE INDEX ix_clinical_note_author ON clinical_note (author_id, updated_at);