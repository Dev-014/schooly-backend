-- Safe after V206. Export only into a restricted review location.
BEGIN TRANSACTION READ ONLY;

SELECT 'grade_scale_bounds' AS issue, school_id, id
FROM exam_grade_scales
WHERE percent_from < 0 OR percent_to > 100 OR percent_from > percent_to
UNION ALL
SELECT 'division_bounds', school_id, id
FROM exam_divisions
WHERE percent_from < 0 OR percent_to > 100 OR percent_from > percent_to
UNION ALL
SELECT 'mark_outside_configured_range', m.school_id, m.id
FROM exam_marks m
JOIN exam_subject_configs c ON c.id = m.exam_subject_config_id
WHERE m.marks_obtained < 0 OR m.marks_obtained > c.max_marks
UNION ALL
SELECT 'exam_scope_mismatch', a.school_id, a.id
FROM exam_applicabilities a
JOIN class c ON c.id = a.class_id
JOIN exam_setups e ON e.id = a.exam_setup_id
LEFT JOIN sections s ON s.id = a.section_id
WHERE a.school_id <> c.school_id OR a.school_id <> e.school_id
   OR (a.section_id IS NOT NULL AND (a.school_id <> s.school_id OR a.class_id <> s.class_id))
UNION ALL
SELECT 'exam_subject_scope_mismatch', c.school_id, c.id
FROM exam_subject_configs c
JOIN exam_setups e ON e.id = c.exam_setup_id
JOIN subjects s ON s.id = c.subject_id
WHERE c.school_id <> e.school_id OR c.school_id <> s.school_id
UNION ALL
SELECT 'attendance_sitting_missing_or_mismatched', a.school_id, a.id
FROM exam_attendances a
JOIN student st ON st.id = a.student_id
LEFT JOIN exam_schedules s ON s.id = a.exam_schedule_id
LEFT JOIN exam_setups e ON e.id = s.exam_setup_id
WHERE s.id IS NULL OR a.school_id <> st.school_id OR a.school_id <> s.school_id
   OR a.exam_setup_id IS DISTINCT FROM s.exam_setup_id
   OR a.term_id <> e.term_id OR a.class_id <> s.class_id
   OR (s.section_id IS NOT NULL AND a.section_id IS DISTINCT FROM s.section_id)
UNION ALL
SELECT 'published_report_without_snapshot', school_id, id
FROM exam_report_cards
WHERE status IN ('GENERATED', 'ISSUED') AND subject_snapshot IS NULL
UNION ALL
SELECT 'legacy_batch_with_no_matching_cards', b.school_id, b.id
FROM exam_report_card_batches b
WHERE b.processed_count > 0 AND NOT EXISTS (
    SELECT 1 FROM exam_report_cards r WHERE r.batch_id = b.id
)
ORDER BY school_id, issue, id;

ROLLBACK;
