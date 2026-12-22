-- Add optional default max/passing (min) marks columns to exam_setups
-- so new subject configurations and schedules inherit the examination's marks scale.
ALTER TABLE exam_setups
    ADD COLUMN IF NOT EXISTS default_max_marks NUMERIC(6, 2) DEFAULT 100.00,
    ADD COLUMN IF NOT EXISTS default_passing_marks NUMERIC(6, 2) DEFAULT 35.00;
