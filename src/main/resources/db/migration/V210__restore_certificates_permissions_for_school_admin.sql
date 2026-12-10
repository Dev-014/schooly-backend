-- Restore CERTIFICATES permissions for role_school_admin_global (revoked in V171)
INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, 'role_school_admin_global', pd.id, 'school', '{}'::jsonb
FROM permission_definitions pd
WHERE pd.module_key = 'CERTIFICATES'
  AND NOT EXISTS (
      SELECT 1
      FROM role_permissions rp
      WHERE rp.role_id = 'role_school_admin_global'
        AND rp.permission_id = pd.id
        AND rp.school_id IS NULL
  );
