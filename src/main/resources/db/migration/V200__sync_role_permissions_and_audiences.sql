-- ============================================================================
-- V200__sync_role_permissions_and_audiences.sql
-- 1. Restores 'staff' audience on operational Fees permissions so custom roles
--    (e.g. Accountant) can be granted all Fees screens instead of only 1 option.
-- 2. Ensures Admin & Super Admin global roles have Report Card view/edit perms.
-- 3. Ensures Teacher global role does not include Online Admission / Referral.
-- ============================================================================

-- 1. Restore 'staff' audience on operational Fees permissions
UPDATE permission_definitions
SET audience = '["staff"]'::jsonb
WHERE permission_key IN (
    'fees.fee_master.view',
    'fees.collect_fees.view',
    'fees.collection_plans.view',
    'fees.demand_notices.view',
    'fees.fee_installments.view',
    'fees.payment_receipts.view',
    'fees.reminder_history.view',
    'fees.search_due_fees.view',
    'fees.fee_invoice.view',
    'fees.fee_invoice.edit',
    'fees.fee_collection.refund'
);

-- 2. Grant Report Card view & edit permissions to School Admin and Super Admin
INSERT INTO role_permissions (school_id, role_id, permission_id, scope_type, scope_config)
SELECT NULL, r.role_id, pd.id, 'school', '{}'::jsonb
FROM (VALUES ('role_super_admin_global'), ('role_school_admin_global')) AS r(role_id)
CROSS JOIN permission_definitions pd
WHERE pd.permission_key IN ('exams_results.report_card.view', 'exams_results.report_card.edit')
ON CONFLICT DO NOTHING;

-- 3. Ensure Teacher global role does not hold Online Admission or Student Referral
DELETE FROM role_permissions rp
USING permission_definitions pd
WHERE rp.permission_id = pd.id
  AND rp.role_id = 'role_teacher_global'
  AND pd.permission_key IN ('students.online_admission.view', 'students.student_referral.view');
