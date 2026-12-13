-- ============================================================================
-- V208__create_front_office_complain_types.sql
-- Shared master table for Front Office Setup (Complain Types) across Web & Mobile
-- ============================================================================

CREATE TABLE IF NOT EXISTS front_office_complain_types (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
    name VARCHAR(150) NOT NULL,
    description TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_fo_complain_types_school
    ON front_office_complain_types (school_id);
