-- Remove leave management staff_leaves.view from Teacher role; teachers use HR Apply Leave instead.
DELETE FROM role_permissions rp
USING roles r, permission_definitions pd
WHERE rp.role_id = r.id
  AND rp.permission_id = pd.id
  AND r.id = 'role_teacher_global'
  AND pd.permission_key = 'leave_management.staff_leaves.view';
