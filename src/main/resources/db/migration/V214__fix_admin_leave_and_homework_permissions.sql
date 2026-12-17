-- V214: Fix Admin Leave permissions (Row 60) and remove student-only homework.portfolio.view from Admin/Teacher (Row 65)

-- 1. Grant staff_hr.apply_leave.view to School Admin & Super Admin so Apply Leave is visible in Admin HR
INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, r.role_id, pd.id, 'own', '{}'::jsonb
FROM (VALUES ('role_super_admin_global'), ('role_school_admin_global')) AS r(role_id)
JOIN permission_definitions pd ON pd.permission_key = 'staff_hr.apply_leave.view'
WHERE NOT EXISTS (
    SELECT 1 FROM role_permissions rp
    WHERE rp.role_id = r.role_id
      AND rp.permission_id = pd.id
      AND rp.school_id IS NULL
);

-- 2. Ensure LEAVE_MANAGEMENT permissions are granted to School Admin & Super Admin
INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, r.role_id, pd.id, 'school', '{}'::jsonb
FROM (VALUES ('role_super_admin_global'), ('role_school_admin_global')) AS r(role_id)
JOIN permission_definitions pd ON pd.permission_key IN (
    'leave_management.student_leaves.view',
    'leave_management.student_leaves.edit',
    'leave_management.staff_leaves.view',
    'leave_management.staff_leaves.edit'
)
WHERE NOT EXISTS (
    SELECT 1 FROM role_permissions rp
    WHERE rp.role_id = r.role_id
      AND rp.permission_id = pd.id
      AND rp.school_id IS NULL
);

-- 3. Ensure LEAVE_MANAGEMENT module is enabled in school_module_access for all schools
UPDATE platform_modules
SET is_default = TRUE
WHERE code = 'LEAVE_MANAGEMENT';

INSERT INTO school_module_access (school_id, module_id, enabled, enabled_at)
SELECT s.id, pm.id, TRUE, CURRENT_TIMESTAMP
FROM schools s
CROSS JOIN platform_modules pm
WHERE pm.code = 'LEAVE_MANAGEMENT'
  AND NOT EXISTS (
      SELECT 1 FROM school_module_access sma
      WHERE sma.school_id = s.id AND sma.module_id = pm.id
  );

UPDATE school_module_access
SET enabled = TRUE, enabled_at = COALESCE(enabled_at, CURRENT_TIMESTAMP)
WHERE module_id IN (SELECT id FROM platform_modules WHERE code = 'LEAVE_MANAGEMENT')
  AND enabled = FALSE;

-- 4. Revoke student-only homework.portfolio.view from Admin/Teacher (Row 65)
DELETE FROM role_permissions rp
USING permission_definitions pd
WHERE rp.permission_id = pd.id
  AND pd.permission_key = 'homework.portfolio.view'
  AND rp.role_id IN ('role_super_admin_global', 'role_school_admin_global', 'role_teacher_global');
