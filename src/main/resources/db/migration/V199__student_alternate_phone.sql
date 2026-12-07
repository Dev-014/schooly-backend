-- Add alternate_phone column to student for parent/guardian alternative contact number
ALTER TABLE student ADD COLUMN IF NOT EXISTS alternate_phone VARCHAR(30);
