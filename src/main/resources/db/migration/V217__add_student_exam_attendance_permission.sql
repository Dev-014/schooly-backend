-- ============================================================================
-- V217__add_student_exam_attendance_permission.sql
-- Adds permission for Students & Parents to view their own Exam Attendance
-- ============================================================================

INSERT INTO permission_definitions (
    id, permission_key, module_key, resource_key, action_key,
    name, description, supported_scope_types, is_sensitive, is_system_permission
)
VALUES (
    'perm_student_exams_attendance_view',
    'student.exams.attendance.view',
    'EXAMS_RESULTS',
    'student_exams',
    'attendance_view',
    'View Exam Attendance',
    'Allows students and parents to view exam sitting attendance records',
    '["self", "linked", "school"]',
    false,
    true
)
ON CONFLICT (id) DO NOTHING;

-- Grant to Student (own records)
INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_student_global', pd.id, 'self', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key = 'student.exams.attendance.view'
ON CONFLICT DO NOTHING;

-- Grant to Parent (linked children's records)
INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_parent_global', pd.id, 'linked', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key = 'student.exams.attendance.view'
ON CONFLICT DO NOTHING;

-- Grant to School Admin & Super Admin
INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_school_admin_global', pd.id, 'school', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key = 'student.exams.attendance.view'
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id, scope_type, scope_config)
SELECT 'role_super_admin_global', pd.id, 'school', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key = 'student.exams.attendance.view'
ON CONFLICT DO NOTHING;
