ALTER TABLE paper_bank_questions
    ALTER COLUMN objective_id DROP NOT NULL,
    ADD COLUMN standalone_curriculum VARCHAR(152),
    ADD CONSTRAINT paper_bank_question_scope CHECK (
        (objective_id IS NOT NULL AND standalone_curriculum IS NULL)
        OR (objective_id IS NULL AND bank = 'CENTRAL'
            AND standalone_curriculum IS NOT NULL AND curriculum_pack_id IS NULL)
    );

CREATE INDEX paper_bank_standalone_curriculum_idx
    ON paper_bank_questions (standalone_curriculum) WHERE objective_id IS NULL;
