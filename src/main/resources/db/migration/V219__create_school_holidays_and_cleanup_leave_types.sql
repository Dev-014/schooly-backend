-- ============================================================================
-- Migration: V219__create_school_holidays_and_cleanup_leave_types.sql
-- Description:
--   1. Create dedicated school_holidays table for paid, auto-applied campus holidays.
--      Teachers never apply for holidays as leave.
--   2. Deactivate any misconfigured leave types named 'holiday' so they no longer
--      appear in Apply Leave dropdowns (safe for existing FK references).
--   3. Ensure every school with leave types has a 'Planned Leave' leave type.
-- ============================================================================

CREATE TABLE IF NOT EXISTS school_holidays (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
    name VARCHAR(150) NOT NULL,
    holiday_date DATE NOT NULL,
    end_date DATE,
    holiday_type VARCHAR(40) NOT NULL DEFAULT 'SCHOOL',
    description TEXT,
    is_paid BOOLEAN NOT NULL DEFAULT TRUE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_school_holidays_school_date
    ON school_holidays (school_id, holiday_date);

-- Deactivate any legacy 'holiday' rows inside school_leave_types
UPDATE school_leave_types
SET status = 'INACTIVE',
    updated_at = CURRENT_TIMESTAMP
WHERE LOWER(TRIM(name)) IN ('holiday', 'holidays', 'public holiday', 'public holidays')
  AND status <> 'INACTIVE';

-- Ensure 'Planned Leave' exists for schools that already configured leave types
INSERT INTO school_leave_types (school_id, name, days_allowed, is_paid, status, created_at, updated_at)
SELECT DISTINCT slt.school_id, 'Planned Leave', 12, TRUE, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP
FROM school_leave_types slt
WHERE NOT EXISTS (
    SELECT 1
    FROM school_leave_types existing
    WHERE existing.school_id = slt.school_id
      AND LOWER(TRIM(existing.name)) = 'planned leave'
);
