ALTER TABLE data_import_jobs
    ADD COLUMN queued_role varchar(32),
    ADD COLUMN lease_token uuid,
    ADD COLUMN lease_until timestamp with time zone,
    ADD COLUMN work_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN next_attempt_at timestamp with time zone,
    ADD COLUMN work_message varchar(255);

CREATE INDEX idx_school_import_queue
    ON data_import_jobs (next_attempt_at, job_id)
    WHERE status IN ('VALIDATION_QUEUED', 'COMMIT_QUEUED');
