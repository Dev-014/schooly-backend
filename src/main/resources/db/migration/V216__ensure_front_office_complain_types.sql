-- ============================================================================
-- V216__ensure_front_office_complain_types.sql
-- Ensures front_office_complain_types exists on databases where version 208
-- was previously occupied by an earlier migration before V208 was reused.
-- Safe and idempotent on both fresh and existing databases.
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
