-- ============================================================================
-- Migration: V218__add_staff_my_attendance_permission.sql
-- Description:
--   1. Add staff_hr.my_attendance.view (My Attendance) under module_key = 'STAFF_HR'
--      with audience = '["staff"]' so it appears in Roles & Permissions ->
--      Human Resource and can be assigned to custom staff roles.
--   2. Auto-grant to role_teacher_global with 'own' scope.
--      Do NOT auto-grant to Admin / Super Admin roles (they already have
--      staff_hr.staff_attendance.view).
-- ============================================================================

INSERT INTO permission_definitions (
    id,
    permission_key,
    module_key,
    resource_key,
    action_key,
    name,
    description,
    supported_scope_types,
    audience,
    requires_assignment,
    is_sensitive,
    is_system_permission,
    is_active,
    created_at
)
VALUES (
    'perm_staff_hr_my_attendance_view',
    'staff_hr.my_attendance.view',
    'STAFF_HR',
    'my_attendance',
    'view',
    'My Attendance',
    'Allows staff and teachers to view their own monthly attendance records',
    '["own", "school"]'::jsonb,
    '["staff"]'::jsonb,
    FALSE,
    FALSE,
    FALSE,
    TRUE,
    CURRENT_TIMESTAMP
)
ON CONFLICT (permission_key) DO UPDATE SET
    module_key = EXCLUDED.module_key,
    resource_key = EXCLUDED.resource_key,
    action_key = EXCLUDED.action_key,
    name = EXCLUDED.name,
    description = EXCLUDED.description,
    supported_scope_types = EXCLUDED.supported_scope_types,
    audience = EXCLUDED.audience,
    is_active = TRUE;

-- Auto-grant to role_teacher_global with 'own' scope
INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, 'role_teacher_global', pd.id, 'own', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.permission_key = 'staff_hr.my_attendance.view'
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions rp
      WHERE rp.role_id = 'role_teacher_global'
        AND rp.permission_id = pd.id
        AND rp.school_id IS NULL
  );
