-- ============================================================================
-- V215__create_exam_types.sql
-- Exam Types master table, default seed per school, and RBAC permissions
-- ============================================================================

CREATE TABLE IF NOT EXISTS exam_types (
    id BIGSERIAL PRIMARY KEY,
    school_id BIGINT NOT NULL REFERENCES schools(id) ON DELETE CASCADE,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    display_order INT NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_exam_types_school_name UNIQUE (school_id, name)
);

CREATE INDEX IF NOT EXISTS idx_exam_types_school ON exam_types(school_id);

-- Seed the 7 canonical default Exam Types for every existing school
INSERT INTO exam_types (school_id, name, description, is_active, display_order)
SELECT s.id, d.name, d.description, TRUE, d.display_order
FROM schools s
CROSS JOIN (
    VALUES
        ('Unit Test', 'Periodic unit or class tests', 1),
        ('Scholastic', 'Regular scholastic assessments', 2),
        ('Half Yearly', 'Mid-session or half-yearly examinations', 3),
        ('Core Science', 'Core science block examinations', 4),
        ('Laboratories', 'Practical and laboratory assessments', 5),
        ('Annual', 'End-of-year annual examinations', 6),
        ('Mock Test', 'Practice or pre-board mock examinations', 7)
) AS d(name, description, display_order)
ON CONFLICT (school_id, name) DO NOTHING;

-- Backfill any existing custom group_name values already used in exam_setups
INSERT INTO exam_types (school_id, name, description, is_active, display_order)
SELECT DISTINCT es.school_id, TRIM(es.group_name), 'Imported from existing examination setup', TRUE, 99
FROM exam_setups es
WHERE es.group_name IS NOT NULL
  AND TRIM(es.group_name) <> ''
ON CONFLICT (school_id, name) DO NOTHING;

-- Register Exam Types permissions in permission_definitions
INSERT INTO permission_definitions (
    id, permission_key, module_key, resource_key, action_key,
    name, description, supported_scope_types, is_sensitive, is_system_permission
)
VALUES
    (
        'perm_exams_results_exam_types_view',
        'exams_results.exam_types.view',
        'EXAMS_RESULTS',
        'exam_types',
        'view',
        'View Exam Types',
        'Allows viewing the master list of exam types',
        '["school"]',
        false,
        true
    ),
    (
        'perm_exams_results_exam_types_edit',
        'exams_results.exam_types.edit',
        'EXAMS_RESULTS',
        'exam_types',
        'edit',
        'Manage Exam Types',
        'Allows creating, editing, and deleting exam types',
        '["school"]',
        true,
        true
    )
ON CONFLICT (id) DO NOTHING;

-- Grant View + Edit to Super Admin & School Admin
INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_super_admin_global', pd.id, 'school', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key IN ('exams_results.exam_types.view', 'exams_results.exam_types.edit')
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_school_admin_global', pd.id, 'school', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key IN ('exams_results.exam_types.view', 'exams_results.exam_types.edit')
ON CONFLICT DO NOTHING;

-- Grant View to Teacher (matching exam_setup_student.view)
INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_teacher_global', pd.id, 'school', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key = 'exams_results.exam_types.view'
ON CONFLICT DO NOTHING;
