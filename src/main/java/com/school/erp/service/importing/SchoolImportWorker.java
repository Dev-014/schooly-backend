package com.school.erp.service.importing;

import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionTimedOutException;

@Component
@RequiredArgsConstructor
@Slf4j
class SchoolImportWorker {
    private final SchoolImportQueue queue;
    private final SchoolImportService imports;
    @Value("${app.school-import.enabled:false}")
    private boolean enabled;

    @Scheduled(initialDelayString = "${app.school-import.poll-interval-ms:2000}",
               fixedDelayString = "${app.school-import.poll-interval-ms:2000}")
    public void poll() {
        if (!enabled) {
            return;
        }
        try {
            queue.claim().ifPresent(this::process);
        } catch (RuntimeException ex) {
            log.warn("School import worker could not advance the queue ({})", ex.getClass().getSimpleName());
        }
    }

    private void process(SchoolImportQueue.Claim claim) {
        try {
            imports.processQueued(claim.schoolId(), claim.jobId(), claim.token());
            log.info("School import job {} advanced on attempt {}", claim.jobId(), claim.attempt());
        } catch (RuntimeException ex) {
            boolean retry = ex instanceof TransientDataAccessException || ex instanceof ImportSchoolBusyException
                    || ex instanceof TransactionTimedOutException;
            String message = "The import could not be applied. Upload the file again or contact support with the job ID.";
            if (ex instanceof ForbiddenException) {
                message = "The administrator or dataset is no longer authorized for this school.";
            } else if (ex instanceof BadRequestException) {
                message = "The academic setup or import input is no longer valid. Review it and upload again.";
            } else if (ex instanceof ConflictException && !retry) {
                message = "School records changed since preview. Upload the file again.";
            }
            log.warn("School import job {} did not advance on attempt {} ({})",
                    claim.jobId(), claim.attempt(), ex.getClass().getSimpleName());
            queue.recordFailure(claim, retry, message);
        }
    }
}
