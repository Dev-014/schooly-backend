# Exams data review

Run `psql -v ON_ERROR_STOP=1 -f docs/exams-data-audit.sql` with a read-only connection after Flyway V206. The report returns issue codes, school IDs and row IDs. It contains no student names, marks or remarks.

Review the output school by school with the original assessment or attendance records. Older generated or issued cards retain their published totals and grades. They have no saved subject breakdown or remarks, so the portal displays their saved totals and leaves those details empty. A batch with no currently associated cards may have been superseded by a later generation. These reports identify candidates for human review.

V206 adds the fields required to store subject scores and remarks at publication and permits separate cards for different exams in the same term. The migration preserves existing report IDs and values. Explicit regeneration republishes the currently saved scores and remark for the selected exam or term.
