-- Keep the public plans distinct from legacy catalog products and existing invoices.
WITH plans(code, name, rate, description, features) AS (
    VALUES
        ('BASIC', 'Standard Plan', 8, 'School ERP on the web',
         '["Student records and admissions","Attendance and academics","Fees and finance","Exams and report cards","Staff and payroll","Library and front office","School website and communication"]'),
        ('PRO', 'Professional Plan', 10, 'All Standard features plus the Schooly mobile app',
         '["Everything in Standard","Schooly mobile app"]')
)
INSERT INTO subscription_plans
    (code, name, price_per_student, monthly_price, annual_price, billing_model, status, description, features)
SELECT code, name, rate, rate, rate * 12, 'PER_STUDENT', 'ACTIVE', description, features
FROM plans
WHERE NOT EXISTS (SELECT 1 FROM subscription_plans sp WHERE sp.code = plans.code);

UPDATE subscription_plans
SET name = CASE code WHEN 'BASIC' THEN 'Standard Plan' ELSE 'Professional Plan' END,
    price_per_student = CASE code WHEN 'BASIC' THEN 8 ELSE 10 END,
    monthly_price = CASE code WHEN 'BASIC' THEN 8 ELSE 10 END,
    annual_price = CASE code WHEN 'BASIC' THEN 96 ELSE 120 END,
    billing_model = 'PER_STUDENT',
    updated_at = CURRENT_TIMESTAMP
WHERE code IN ('BASIC', 'PRO');

INSERT INTO plan_modules (plan_id, module_id)
SELECT p.id, m.id
FROM subscription_plans p
CROSS JOIN platform_modules m
WHERE p.code IN ('BASIC', 'PRO') AND m.status = 'ACTIVE'
  AND m.code IN ('DASHBOARD', 'STUDENTS', 'STAFF_HR', 'ATTENDANCE', 'LEAVE_MANAGEMENT',
                 'FRONT_OFFICE', 'FRONT_CMS', 'EXAMS_RESULTS', 'HOMEWORK', 'ACADEMICS',
                 'FEES', 'INCOME', 'EXPENSE', 'LIBRARY', 'COMMUNICATION', 'CERTIFICATES',
                 'SETTINGS', 'QUESTION_PAPER')
ON CONFLICT DO NOTHING;
