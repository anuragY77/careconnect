CREATE TABLE encounter_diagnosis (
    diagnosis_id BIGSERIAL PRIMARY KEY,
    encounter_id BIGINT       NOT NULL,
    patient_id   BIGINT       NOT NULL,
    icd10_code   VARCHAR(10)  NOT NULL REFERENCES icd10_code (code),
    description  VARCHAR(200) NOT NULL,
    is_primary   BOOLEAN      NOT NULL DEFAULT FALSE,
    status       VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    recorded_by  BIGINT       NOT NULL REFERENCES app_user (user_id),
    recorded_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    removed_by   BIGINT REFERENCES app_user (user_id),
    removed_at   TIMESTAMPTZ,
    version      BIGINT       NOT NULL DEFAULT 0,

    CONSTRAINT fk_encounter_diagnosis_encounter FOREIGN KEY (encounter_id, patient_id)
        REFERENCES encounter (encounter_id, patient_id),
    CONSTRAINT ck_encounter_diagnosis_status CHECK (status IN ('ACTIVE', 'REMOVED')),
    CONSTRAINT ck_encounter_diagnosis_description CHECK (btrim(description) <> ''),
    CONSTRAINT ck_encounter_diagnosis_removed CHECK (
        (status = 'ACTIVE' AND removed_by IS NULL AND removed_at IS NULL)
        OR (status = 'REMOVED' AND removed_by IS NOT NULL AND removed_at IS NOT NULL AND removed_at >= recorded_at))
);

CREATE UNIQUE INDEX uq_encounter_diagnosis_active_code
    ON encounter_diagnosis (encounter_id, icd10_code) WHERE status = 'ACTIVE';

CREATE UNIQUE INDEX uq_encounter_diagnosis_active_primary
    ON encounter_diagnosis (encounter_id) WHERE status = 'ACTIVE' AND is_primary;

CREATE INDEX ix_encounter_diagnosis_encounter ON encounter_diagnosis (encounter_id, recorded_at, diagnosis_id);

CREATE FUNCTION encounter_diagnosis_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'encounter diagnoses cannot be deleted'
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF OLD.status = 'REMOVED' THEN
        RAISE EXCEPTION 'a removed diagnosis cannot be changed'
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    IF NEW.encounter_id <> OLD.encounter_id OR NEW.patient_id <> OLD.patient_id
        OR NEW.icd10_code <> OLD.icd10_code OR NEW.description <> OLD.description
        OR NEW.is_primary <> OLD.is_primary OR NEW.recorded_by <> OLD.recorded_by
        OR NEW.recorded_at <> OLD.recorded_at THEN
        RAISE EXCEPTION 'only the status of a diagnosis can change'
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_encounter_diagnosis_guard
    BEFORE UPDATE OR DELETE ON encounter_diagnosis
    FOR EACH ROW EXECUTE FUNCTION encounter_diagnosis_guard();