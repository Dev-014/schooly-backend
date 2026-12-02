-- One subject name per school, matching the rule the bulk import already applies.
CREATE UNIQUE INDEX IF NOT EXISTS uq_subject_school_name ON subjects (school_id, lower(btrim(name)));
