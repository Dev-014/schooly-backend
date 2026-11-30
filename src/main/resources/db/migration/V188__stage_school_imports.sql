ALTER TABLE data_import_jobs
    ADD COLUMN template_version integer,
    ADD COLUMN academic_year_id bigint,
    ADD COLUMN uploaded_by bigint,
    ADD COLUMN confirmed_by bigint,
    ADD COLUMN source_digest varchar(64),
    ADD COLUMN staged_rows text,
    ADD COLUMN preview_data text,
    ADD COLUMN expires_at timestamp with time zone;

CREATE INDEX data_import_pilot_school_history
    ON data_import_jobs (school_id, job_id DESC)
    WHERE template_version IS NOT NULL;

CREATE INDEX data_import_pilot_staging_expiry
    ON data_import_jobs (expires_at)
    WHERE staged_rows IS NOT NULL;
