ALTER TABLE paper_editions
    ALTER COLUMN class_id DROP NOT NULL,
    ALTER COLUMN subject_id DROP NOT NULL,
    ALTER COLUMN academic_year_id DROP NOT NULL,
    ADD COLUMN curriculum VARCHAR(152),
    ADD CONSTRAINT paper_editions_scope_check CHECK (
        (class_id IS NULL AND subject_id IS NULL AND academic_year_id IS NULL AND curriculum IS NOT NULL)
        OR (class_id IS NOT NULL AND subject_id IS NOT NULL AND academic_year_id IS NOT NULL)
    );

CREATE INDEX paper_editions_central_curriculum_idx
    ON paper_editions (school_id, curriculum, id DESC)
    WHERE class_id IS NULL;
