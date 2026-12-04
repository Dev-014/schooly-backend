package com.school.erp.service.importing;

import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@Slf4j
public class SchoolImportWorker {
    public record JobQueued(long schoolId, long jobId) {}

    private final SchoolImportQueue queue;
    private final SchoolImportService imports;
    private final ScheduledExecutorService wakeExecutor;
    private final boolean enabled;
    private final AtomicBoolean wakeRequested = new AtomicBoolean(false);
    private final AtomicBoolean draining = new AtomicBoolean(false);

    @Autowired
    SchoolImportWorker(SchoolImportQueue queue,
                       SchoolImportService imports,
                       @Value("${app.school-import.enabled:false}") boolean enabled) {
        this(queue, imports, Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "school-import-worker");
            thread.setDaemon(true);
            return thread;
        }), enabled);
    }

    SchoolImportWorker(SchoolImportQueue queue,
                       SchoolImportService imports,
                       ScheduledExecutorService wakeExecutor,
                       boolean enabled) {
        this.queue = queue;
        this.imports = imports;
        this.wakeExecutor = wakeExecutor;
        this.enabled = enabled;
    }

    @PreDestroy
    void shutdown() {
        wakeExecutor.shutdownNow();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onJobQueued(JobQueued event) {
        nudge();
    }

    void nudge() {
        if (!enabled) {
            return;
        }
        wakeRequested.set(true);
        scheduleDrain(0L);
    }

    @Scheduled(initialDelayString = "${app.school-import.poll-interval-ms:60000}",
               fixedDelayString = "${app.school-import.poll-interval-ms:60000}")
    public void poll() {
        if (!enabled) {
            return;
        }
        runDrain(true);
    }

    void runDrain(boolean checkPendingFirst) {
        if (!draining.compareAndSet(false, true)) {
            return;
        }
        try {
            boolean checkFirst = checkPendingFirst && !wakeRequested.get();
            do {
                wakeRequested.set(false);
                if (checkFirst && !queue.hasPendingWork()) {
                    break;
                }
                checkFirst = false;
                while (enabled) {
                    var claimed = queue.claim();
                    if (claimed.isEmpty()) {
                        break;
                    }
                    process(claimed.get());
                }
            } while (enabled && wakeRequested.get());
        } catch (RuntimeException ex) {
            log.warn("School import worker could not advance the queue ({})", ex.getClass().getSimpleName());
        } finally {
            draining.set(false);
            if (enabled && wakeRequested.get()) {
                scheduleDrain(0L);
            }
        }
    }

    private void scheduleDrain(long delayMs) {
        try {
            if (delayMs <= 0L) {
                wakeExecutor.execute(() -> runDrain(false));
            } else {
                wakeExecutor.schedule(this::nudge, delayMs, TimeUnit.MILLISECONDS);
            }
        } catch (RejectedExecutionException ignored) {
            // Context is shutting down; periodic safety sweep will recover on next boot.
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
            if (retry && claim.attempt() < SchoolImportQueue.MAX_ATTEMPTS) {
                long retryDelayMs = (long) (Math.scalb(5.0, claim.attempt() - 1) * 1000L) + 250L;
                scheduleDrain(retryDelayMs);
            }
        }
    }
}
