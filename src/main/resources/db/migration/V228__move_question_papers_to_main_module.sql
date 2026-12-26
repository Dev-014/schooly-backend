-- Move Question Papers permissions out of EXAMS_RESULTS into the standalone QUESTION_PAPER main module.
-- Preserving permission_definitions.id keeps all existing role_permissions grants intact.
UPDATE permission_definitions
SET permission_key = 'question_paper.papers.' || action_key,
    module_key = 'QUESTION_PAPER'
WHERE id IN (
    'perm_exam_papers_view',
    'perm_exam_papers_edit',
    'perm_exam_papers_review',
    'perm_exam_papers_syllabus'
);

-- Align the standalone module display name and mark it default-enabled.
UPDATE platform_modules
SET name = 'Question Papers',
    is_default = TRUE,
    status = 'ACTIVE'
WHERE code = 'QUESTION_PAPER';

-- Preserve access for every school that already has Exams & Results enabled.
UPDATE school_module_access target
SET enabled = TRUE,
    updated_at = NOW()
FROM platform_modules pm_qp
JOIN platform_modules pm_er ON pm_er.code = 'EXAMS_RESULTS'
JOIN school_module_access src ON src.module_id = pm_er.id
WHERE pm_qp.code = 'QUESTION_PAPER'
  AND target.module_id = pm_qp.id
  AND target.school_id = src.school_id
  AND src.enabled = TRUE
  AND target.enabled = FALSE;

INSERT INTO school_module_access (school_id, module_id, enabled, enabled_at, updated_at)
SELECT src.school_id, pm_qp.id, TRUE, NOW(), NOW()
FROM school_module_access src
JOIN platform_modules pm_er ON pm_er.id = src.module_id AND pm_er.code = 'EXAMS_RESULTS'
JOIN platform_modules pm_qp ON pm_qp.code = 'QUESTION_PAPER'
WHERE src.enabled = TRUE
  AND NOT EXISTS (
      SELECT 1 FROM school_module_access existing
      WHERE existing.school_id = src.school_id AND existing.module_id = pm_qp.id
  );
