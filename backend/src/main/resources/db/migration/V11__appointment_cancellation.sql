ALTER TABLE appointment
    ADD COLUMN cancelled_reason  VARCHAR(255),
    ADD COLUMN cancelled_at      TIMESTAMPTZ,
    ADD COLUMN cancelled_by      BIGINT REFERENCES app_user (user_id),
    ADD COLUMN late_cancellation BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT ck_appointment_cancellation CHECK (
        (status = 'CANCELLED'
            AND cancelled_at IS NOT NULL
            AND cancelled_by IS NOT NULL
            AND cancelled_reason IS NOT NULL
            AND btrim(cancelled_reason) <> '')
        OR (status <> 'CANCELLED'
            AND cancelled_at IS NULL
            AND cancelled_by IS NULL
            AND cancelled_reason IS NULL
            AND late_cancellation = FALSE));