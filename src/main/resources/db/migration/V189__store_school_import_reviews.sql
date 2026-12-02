CREATE TABLE data_import_review_rows (
    job_id bigint NOT NULL REFERENCES data_import_jobs (job_id) ON DELETE CASCADE,
    row_number bigint NOT NULL,
    action varchar(16) NOT NULL,
    field varchar(100),
    message varchar(255),
    PRIMARY KEY (job_id, row_number)
);
