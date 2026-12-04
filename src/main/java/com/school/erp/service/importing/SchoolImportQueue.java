package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Component
@RequiredArgsConstructor
class SchoolImportQueue {
    static final long QUEUE_LOCK_KEY = 0x534348494D504F52L;
    static final int MAX_ATTEMPTS = 3;
    private final JdbcTemplate jdbc;

    record Claim(long jobId, long schoolId, UUID token, int attempt) {}

    public boolean hasPendingWork() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM data_import_jobs
                    WHERE status IN ('VALIDATION_QUEUED', 'COMMIT_QUEUED')
                      AND (
                          (work_attempts >= ? AND lease_until <= CURRENT_TIMESTAMP)
                          OR (next_attempt_at <= CURRENT_TIMESTAMP AND expires_at > CURRENT_TIMESTAMP
                              AND (lease_until IS NULL OR lease_until <= CURRENT_TIMESTAMP) AND work_attempts < ?)
                      )
                )
                """, Boolean.class, MAX_ATTEMPTS, MAX_ATTEMPTS));
    }

    @Transactional(timeout = 5)
    public Optional<Claim> claim() {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class, QUEUE_LOCK_KEY))) {
            return Optional.empty();
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM data_import_jobs
                    WHERE status IN ('VALIDATION_QUEUED', 'COMMIT_QUEUED') AND lease_until > CURRENT_TIMESTAMP
                )
                """, Boolean.class))) {
            return Optional.empty();
        }
        jdbc.update("""
                WITH abandoned AS (
                    SELECT job_id FROM data_import_jobs
                    WHERE status IN ('VALIDATION_QUEUED', 'COMMIT_QUEUED') AND work_attempts >= ?
                        AND lease_until <= CURRENT_TIMESTAMP
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE data_import_jobs j SET status = 'FAILED', staged_rows = NULL, next_attempt_at = NULL,
                    lease_token = NULL, lease_until = NULL, updated_at = CURRENT_TIMESTAMP,
                    work_message = 'The import stopped after repeated interruptions. Upload the file again.'
                FROM abandoned WHERE j.job_id = abandoned.job_id
                """, MAX_ATTEMPTS);
        UUID token = UUID.randomUUID();
        return jdbc.query("""
                WITH candidate AS (
                    SELECT job_id FROM data_import_jobs
                    WHERE status IN ('VALIDATION_QUEUED', 'COMMIT_QUEUED')
                        AND next_attempt_at <= CURRENT_TIMESTAMP AND expires_at > CURRENT_TIMESTAMP
                        AND (lease_until IS NULL OR lease_until <= CURRENT_TIMESTAMP) AND work_attempts < ?
                    ORDER BY next_attempt_at, job_id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE data_import_jobs j SET lease_token = ?,
                    lease_until = CURRENT_TIMESTAMP + INTERVAL '2 minutes',
                    work_attempts = work_attempts + 1, updated_at = CURRENT_TIMESTAMP
                FROM candidate WHERE j.job_id = candidate.job_id
                RETURNING j.job_id, j.school_id, j.work_attempts
                """, (rs, n) -> new Claim(rs.getLong(1), rs.getLong(2), token, rs.getInt(3)), MAX_ATTEMPTS, token)
                .stream().findFirst();
    }

    @Transactional(timeout = 5)
    public void recordFailure(Claim claim, boolean transientFailure, String message) {
        boolean retry = transientFailure && claim.attempt() < MAX_ATTEMPTS;
        if (retry) {
            jdbc.update("""
                    UPDATE data_import_jobs SET lease_token = NULL, lease_until = NULL,
                        next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => ?),
                        updated_at = CURRENT_TIMESTAMP
                    WHERE job_id = ? AND lease_token = ?
                    """, Math.scalb(5.0, claim.attempt() - 1), claim.jobId(), claim.token());
        } else {
            int updated = jdbc.update("""
                    UPDATE data_import_jobs SET status = 'FAILED', staged_rows = NULL, work_message = ?,
                        lease_token = NULL, lease_until = NULL, next_attempt_at = NULL, updated_at = CURRENT_TIMESTAMP
                    WHERE job_id = ? AND lease_token = ?
                    """, message, claim.jobId(), claim.token());
            if (updated == 1) {
                jdbc.update("DELETE FROM data_import_review_rows WHERE job_id = ?", claim.jobId());
            }
        }
    }
}
