-- Enable CERTIFICATES module for existing schools in school_module_access
UPDATE platform_modules
SET default_enabled = TRUE
WHERE code = 'CERTIFICATES';

INSERT INTO school_module_access (school_id, module_id, enabled, enabled_at)
SELECT s.id, pm.id, TRUE, CURRENT_TIMESTAMP
FROM schools s
CROSS JOIN platform_modules pm
WHERE pm.code = 'CERTIFICATES'
  AND NOT EXISTS (
      SELECT 1 FROM school_module_access sma
      WHERE sma.school_id = s.id AND sma.module_id = pm.id
  );

UPDATE school_module_access
SET enabled = TRUE, enabled_at = COALESCE(enabled_at, CURRENT_TIMESTAMP)
WHERE module_id IN (SELECT id FROM platform_modules WHERE code = 'CERTIFICATES')
  AND enabled = FALSE;
