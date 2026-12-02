package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

@Configuration
@EnableScheduling
@RequiredArgsConstructor
class ImportRetention {
    private final JdbcTemplate jdbc;

    @Scheduled(initialDelay = 60_000, fixedDelay = 600_000)
    @Transactional
    public void purgeExpiredStaging() {
        jdbc.update("""
                UPDATE data_import_jobs
                SET staged_rows = NULL, lease_token = NULL, lease_until = NULL, next_attempt_at = NULL,
                    status = CASE WHEN status IN ('READY_TO_CONFIRM', 'BLOCKED', 'VALIDATION_QUEUED', 'COMMIT_QUEUED') THEN 'EXPIRED' ELSE status END
                WHERE expires_at <= CURRENT_TIMESTAMP AND staged_rows IS NOT NULL
                """);
        jdbc.update("""
                DELETE FROM data_import_review_rows
                WHERE job_id IN (SELECT job_id FROM data_import_jobs WHERE expires_at <= CURRENT_TIMESTAMP)
                """);
    }
}
