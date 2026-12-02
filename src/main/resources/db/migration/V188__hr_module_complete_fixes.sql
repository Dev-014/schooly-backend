-- V188: HR Module Complete Fixes & Integrations
-- Non-destructive additive schema updates for:
-- 1. School geofence coordinates & radius for mobile location-based attendance
-- 2. Staff deactivation audit fields
-- 3. Staff attendance location & audit trail
-- 4. Staff leave half-day / approval workflow & audit logs
-- 5. Leave type active/inactive & pending reservation policy
-- 6. Staff payroll attendance/leave breakdown, finalization, reversal & audit logs

ALTER TABLE schools
    ADD COLUMN IF NOT EXISTS attendance_latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS attendance_longitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS attendance_radius_meters INTEGER DEFAULT 200;

ALTER TABLE staff
    ADD COLUMN IF NOT EXISTS inactive_date DATE,
    ADD COLUMN IF NOT EXISTS inactive_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS inactive_remarks TEXT,
    ADD COLUMN IF NOT EXISTS deactivated_by BIGINT,
    ADD COLUMN IF NOT EXISTS deactivated_at TIMESTAMP;

ALTER TABLE staff_attendance
    ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS marked_via VARCHAR(30) DEFAULT 'WEB',
    ADD COLUMN IF NOT EXISTS location_address VARCHAR(500),
    ADD COLUMN IF NOT EXISTS distance_meters DOUBLE PRECISION;

CREATE TABLE IF NOT EXISTS staff_attendance_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL,
    staff_attendance_id BIGINT NOT NULL,
    staff_id BIGINT NOT NULL,
    attendance_date DATE NOT NULL,
    previous_status VARCHAR(50),
    new_status VARCHAR(50),
    previous_notes TEXT,
    new_notes TEXT,
    changed_by_user_id BIGINT,
    changed_by_name VARCHAR(255),
    reason VARCHAR(500),
    changed_at TIMESTAMP NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_staff_att_audit_school_date
    ON staff_attendance_audit_logs (school_id, attendance_date);

ALTER TABLE school_leave_types
    ADD COLUMN IF NOT EXISTS status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    ADD COLUMN IF NOT EXISTS policy_notes TEXT,
    ADD COLUMN IF NOT EXISTS reserve_on_pending BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE staff_leaves
    ADD COLUMN IF NOT EXISTS day_type VARCHAR(40) DEFAULT 'FULL_DAY',
    ADD COLUMN IF NOT EXISTS is_unpaid BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS approver_staff_id BIGINT,
    ADD COLUMN IF NOT EXISTS approved_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS rejection_reason TEXT;

CREATE TABLE IF NOT EXISTS leave_approval_configs (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL,
    approval_level INTEGER NOT NULL DEFAULT 1,
    approver_type VARCHAR(30) NOT NULL,
    role_id VARCHAR(100),
    staff_id BIGINT,
    responsibilities VARCHAR(500),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_leave_approval_cfg_school
    ON leave_approval_configs (school_id, is_active);

CREATE TABLE IF NOT EXISTS staff_leave_approval_logs (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL,
    staff_leave_id BIGINT NOT NULL,
    approval_level INTEGER NOT NULL DEFAULT 1,
    action VARCHAR(30) NOT NULL,
    actor_user_id BIGINT,
    actor_staff_id BIGINT,
    actor_name VARCHAR(255),
    comments TEXT,
    acted_at TIMESTAMP NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_staff_leave_approval_logs_leave
    ON staff_leave_approval_logs (staff_leave_id);

ALTER TABLE staff_payrolls
    ADD COLUMN IF NOT EXISTS working_days INTEGER DEFAULT 30,
    ADD COLUMN IF NOT EXISTS payable_days NUMERIC(6,2) DEFAULT 30,
    ADD COLUMN IF NOT EXISTS absent_days NUMERIC(6,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS unpaid_leave_days NUMERIC(6,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS leave_deduction NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS advance_deduction NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS hra NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS da NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS ta NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS special_allowance NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS pf NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS tds NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS esic NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS other_deductions NUMERIC(12,2) DEFAULT 0,
    ADD COLUMN IF NOT EXISTS finalized_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS finalized_by BIGINT,
    ADD COLUMN IF NOT EXISTS is_reversed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS reversed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS reversed_by BIGINT,
    ADD COLUMN IF NOT EXISTS reversal_reason TEXT;

CREATE TABLE IF NOT EXISTS staff_payroll_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL,
    payroll_id BIGINT NOT NULL,
    staff_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    previous_status VARCHAR(30),
    new_status VARCHAR(30),
    net_amount NUMERIC(12,2),
    actor_user_id BIGINT,
    actor_name VARCHAR(255),
    reason TEXT,
    created_at TIMESTAMP NOT NULL DEFAULT NOW()
);
CREATE INDEX IF NOT EXISTS idx_staff_payroll_audit_school
    ON staff_payroll_audit_logs (school_id, payroll_id);
