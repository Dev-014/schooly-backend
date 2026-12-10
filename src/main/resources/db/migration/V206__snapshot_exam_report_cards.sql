ALTER TABLE exam_report_cards
    ALTER COLUMN total_marks TYPE numeric(12,2),
    ALTER COLUMN max_marks TYPE numeric(12,2),
    ALTER COLUMN grade TYPE varchar(100),
    ALTER COLUMN division TYPE varchar(100),
    ADD COLUMN subject_snapshot jsonb,
    ADD COLUMN teacher_remarks text,
    DROP CONSTRAINT uq_exam_report_card_entry;

CREATE UNIQUE INDEX uq_exam_report_card_by_exam
    ON exam_report_cards (school_id, term_id, student_id, generation_mode, exam_setup_id)
    WHERE exam_setup_id IS NOT NULL;

CREATE UNIQUE INDEX uq_exam_report_card_without_exam
    ON exam_report_cards (school_id, term_id, student_id, generation_mode)
    WHERE exam_setup_id IS NULL;
