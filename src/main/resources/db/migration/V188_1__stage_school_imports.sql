-- Import staging columns. Versioned 188.1 because shared databases already use V188 for HR module fixes.
-- Idempotent so it is safe on databases that received these columns through V194.
ALTER TABLE data_import_jobs
    ADD COLUMN IF NOT EXISTS template_version integer,
    ADD COLUMN IF NOT EXISTS academic_year_id bigint,
    ADD COLUMN IF NOT EXISTS uploaded_by bigint,
    ADD COLUMN IF NOT EXISTS confirmed_by bigint,
    ADD COLUMN IF NOT EXISTS source_digest varchar(64),
    ADD COLUMN IF NOT EXISTS staged_rows text,
    ADD COLUMN IF NOT EXISTS preview_data text,
    ADD COLUMN IF NOT EXISTS expires_at timestamp with time zone;

CREATE INDEX IF NOT EXISTS data_import_pilot_school_history
    ON data_import_jobs (school_id, job_id DESC) WHERE template_version IS NOT NULL;
CREATE INDEX IF NOT EXISTS data_import_pilot_staging_expiry
    ON data_import_jobs (expires_at) WHERE staged_rows IS NOT NULL;
