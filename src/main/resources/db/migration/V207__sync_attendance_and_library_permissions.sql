-- ============================================================================
-- V207__sync_attendance_and_library_permissions.sql
-- 1. Remove extra Attendance permission definitions (Analytics, Student Attendance,
--    Attendance Reports) from Role & Permission -> Attendance.
-- 2. Ensure Book List permission (library.book_list.view) is present and granted
--    to School Admin and Super Admin for Admin Library & Role & Permission.
-- ============================================================================

-- 1. Remove extra 3 Attendance options from role_permissions and permission_definitions
DELETE FROM role_permissions rp
USING permission_definitions pd
WHERE rp.permission_id = pd.id
  AND pd.permission_key IN (
      'attendance.attendance_analytics.view',
      'attendance.student_attendance.view',
      'attendance.attendance_reports.view'
  );

DELETE FROM permission_definitions
WHERE permission_key IN (
    'attendance.attendance_analytics.view',
    'attendance.student_attendance.view',
    'attendance.attendance_reports.view'
);

-- 2. Ensure library.book_list.view exists in permission_definitions and is granted to School Admin & Super Admin
INSERT INTO permission_definitions (
    id, permission_key, module_key, resource_key, action_key,
    name, description, supported_scope_types, is_sensitive, is_system_permission, audience
)
VALUES (
    'perm_library_book_list_view',
    'library.book_list.view',
    'LIBRARY',
    'book_list',
    'view',
    'Access Book List',
    'Allows viewing book list and catalog inventory',
    '["school"]'::jsonb,
    false,
    true,
    '["staff"]'::jsonb
)
ON CONFLICT (id) DO UPDATE SET
    permission_key = EXCLUDED.permission_key,
    module_key = EXCLUDED.module_key,
    resource_key = EXCLUDED.resource_key,
    action_key = EXCLUDED.action_key,
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    audience = EXCLUDED.audience;

INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, r.role_id, pd.id, 'school', '{}'::jsonb
FROM (VALUES ('role_super_admin_global'), ('role_school_admin_global')) AS r(role_id)
CROSS JOIN permission_definitions pd
WHERE pd.permission_key = 'library.book_list.view'
ON CONFLICT DO NOTHING;
