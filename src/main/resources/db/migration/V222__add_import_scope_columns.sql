-- Add optional upload scope columns for class/section-wise student imports and role-wise staff imports.
ALTER TABLE data_import_jobs
    ADD COLUMN IF NOT EXISTS target_class_id bigint,
    ADD COLUMN IF NOT EXISTS target_section_id bigint,
    ADD COLUMN IF NOT EXISTS target_role_id varchar(50);
