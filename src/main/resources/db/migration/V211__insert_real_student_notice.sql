-- Insert 1 real notice for all existing schools in cms_notices
INSERT INTO cms_notices (
    school_id,
    title,
    notice_date,
    description,
    url,
    sidebar,
    created_at,
    updated_at
)
SELECT
    s.id,
    'Annual Examination Schedule & Winter Break Circular 2026-27',
    '2026-12-11',
    '<p>Dear Students and Parents,</p><p>Please note that the Annual Examination timetable for Classes I to XII has been finalized. Examinations will commence from <strong>15th January 2027</strong>, and Winter Break will be observed from <strong>24th December 2026 to 4th January 2027</strong>.</p><p>Students are advised to complete all pending practical files and project submissions before 22nd December 2026.</p>',
    'https://erp.schooly.com/news/annual-examination-schedule-winter-break-2026-27',
    TRUE,
    CURRENT_TIMESTAMP,
    CURRENT_TIMESTAMP
FROM schools s
WHERE NOT EXISTS (
    SELECT 1
    FROM cms_notices n
    WHERE n.school_id = s.id
      AND n.title = 'Annual Examination Schedule & Winter Break Circular 2026-27'
);
