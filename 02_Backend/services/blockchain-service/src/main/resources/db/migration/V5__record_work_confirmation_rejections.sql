ALTER TABLE work_registration_confirmation_outbox
    ADD COLUMN failed_at timestamptz,
    ADD COLUMN failure_status smallint,
    ADD CONSTRAINT ck_work_confirmation_failure_pair CHECK (
        (failed_at IS NULL AND failure_status IS NULL)
        OR (failed_at IS NOT NULL AND failure_status IN (400, 409))
    ),
    ADD CONSTRAINT ck_work_confirmation_delivery_terminal CHECK (
        delivered_at IS NULL OR failed_at IS NULL
    );

DROP INDEX idx_work_confirmation_pending;
CREATE INDEX idx_work_confirmation_pending
    ON work_registration_confirmation_outbox (next_attempt_at, id)
    WHERE delivered_at IS NULL AND failed_at IS NULL;
