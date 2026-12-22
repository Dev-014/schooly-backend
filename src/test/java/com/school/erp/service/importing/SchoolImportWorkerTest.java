package com.school.erp.service.importing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.ConflictException;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.superadmin.EntitlementService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SchoolImportWorkerTest {

    @Test
    void idleSafetyPollSkipsClaimTransactionWhenPartialIndexHasNoPendingWork() {
        var queue = mock(SchoolImportQueue.class);
        var imports = mock(SchoolImportService.class);
        var executor = mock(ScheduledExecutorService.class);
        when(queue.hasPendingWork()).thenReturn(false);

        var worker = new SchoolImportWorker(queue, imports, executor, true);
        worker.poll();

        verify(queue, times(1)).hasPendingWork();
        verify(queue, never()).claim();
        verifyNoInteractions(imports);
    }

    @Test
    void jobQueuedEventDrainsAllAvailableClaimsImmediatelyWithoutWaitingForNextPoll() {
        var queue = mock(SchoolImportQueue.class);
        var imports = mock(SchoolImportService.class);
        var executor = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).when(executor).execute(any(Runnable.class));

        UUID token1 = UUID.randomUUID();
        UUID token2 = UUID.randomUUID();
        var claim1 = new SchoolImportQueue.Claim(101L, 1000L, token1, 1);
        var claim2 = new SchoolImportQueue.Claim(102L, 1000L, token2, 1);
        when(queue.claim())
                .thenReturn(Optional.of(claim1))
                .thenReturn(Optional.of(claim2))
                .thenReturn(Optional.empty());

        var worker = new SchoolImportWorker(queue, imports, executor, true);
        worker.onJobQueued(new SchoolImportWorker.JobQueued(1000L, 101L));

        verify(queue, never()).hasPendingWork();
        verify(queue, times(3)).claim();
        verify(imports).processQueued(1000L, 101L, token1);
        verify(imports).processQueued(1000L, 102L, token2);
    }

    @Test
    void transientSchoolBusyFailureSchedulesTargetedRetryWakeupWhileTerminalAttemptDoesNot() {
        var queue = mock(SchoolImportQueue.class);
        var imports = mock(SchoolImportService.class);
        var executor = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).when(executor).execute(any(Runnable.class));

        UUID token1 = UUID.randomUUID();
        UUID token3 = UUID.randomUUID();
        var attempt1 = new SchoolImportQueue.Claim(201L, 1000L, token1, 1);
        var attempt3 = new SchoolImportQueue.Claim(202L, 1000L, token3, SchoolImportQueue.MAX_ATTEMPTS);
        when(queue.claim())
                .thenReturn(Optional.of(attempt1))
                .thenReturn(Optional.of(attempt3))
                .thenReturn(Optional.empty());
        doThrow(new ImportSchoolBusyException()).when(imports).processQueued(eq(1000L), anyLong(), any());

        var worker = new SchoolImportWorker(queue, imports, executor, true);
        worker.onJobQueued(new SchoolImportWorker.JobQueued(1000L, 201L));

        verify(queue).recordFailure(eq(attempt1), eq(true), anyString());
        verify(queue).recordFailure(eq(attempt3), eq(true), anyString());
        verify(executor, times(1)).schedule(any(Runnable.class), eq(5250L), eq(TimeUnit.MILLISECONDS));
    }

    @Test
    void nonRetryableConflictRecordsPermanentFailureWithoutSchedulingWakeup() {
        var queue = mock(SchoolImportQueue.class);
        var imports = mock(SchoolImportService.class);
        var executor = mock(ScheduledExecutorService.class);
        doAnswer(invocation -> {
            Runnable task = invocation.getArgument(0);
            task.run();
            return null;
        }).when(executor).execute(any(Runnable.class));

        UUID token = UUID.randomUUID();
        var claim = new SchoolImportQueue.Claim(301L, 1000L, token, 1);
        when(queue.claim()).thenReturn(Optional.of(claim)).thenReturn(Optional.empty());
        doThrow(new ConflictException("stale")).when(imports).processQueued(1000L, 301L, token);

        var worker = new SchoolImportWorker(queue, imports, executor, true);
        worker.onJobQueued(new SchoolImportWorker.JobQueued(1000L, 301L));

        verify(queue).recordFailure(claim, false, "School records changed since preview. Upload the file again.");
        verify(executor, never()).schedule(any(Runnable.class), anyLong(), any());
    }

    @Test
    void disabledWorkerIgnoresBothScheduledPollsAndQueuedEvents() {
        var queue = mock(SchoolImportQueue.class);
        var imports = mock(SchoolImportService.class);
        var executor = mock(ScheduledExecutorService.class);

        var worker = new SchoolImportWorker(queue, imports, executor, false);
        worker.poll();
        worker.onJobQueued(new SchoolImportWorker.JobQueued(1000L, 401L));

        verifyNoInteractions(queue, imports, executor);
    }

    @Test
    @SuppressWarnings("unchecked")
    void uploadPublishesJobQueuedEventForPostCommitWakeup() {
        var auth = mock(AuthContextService.class);
        var jdbc = mock(JdbcTemplate.class);
        var entitlements = mock(EntitlementService.class);
        var events = mock(ApplicationEventPublisher.class);
        var service = new SchoolImportService(auth, jdbc, new ObjectMapper(),
                mock(StudentPlacementImport.class), entitlements,
                mock(SchoolMasterImport.class), mock(GuardianImport.class), events);

        when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(11L, 1000L, UserRole.ADMIN));
        when(jdbc.queryForObject(contains("FROM user_role_mappings"), eq(Boolean.class), any(), any(), any(), any()))
                .thenReturn(true);
        when(jdbc.query(contains("SELECT status FROM schools WHERE id = ?"), any(org.springframework.jdbc.core.RowMapper.class), eq(1000L)))
                .thenReturn(List.of("ACTIVE"));
        when(jdbc.query(contains("FROM data_import_jobs"), any(org.springframework.jdbc.core.RowMapper.class),
                any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of());
        when(jdbc.queryForObject(contains("FOR UPDATE NOWAIT"), eq(String.class), eq(1000L)))
                .thenReturn("ACTIVE");
        when(jdbc.queryForObject(contains("SELECT count(*) FROM data_import_jobs"), eq(Integer.class), eq(1000L)))
                .thenReturn(0);
        when(jdbc.queryForObject(contains("INSERT INTO data_import_jobs"), eq(Long.class),
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(777L);

        String csv = "class_name,grade,section_name,room_number,capacity\nGrade 7,7,A,,40\n";
        var file = new MockMultipartFile("file", "classes.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        var job = service.upload(1000L, "CLASSES_AND_SECTIONS", 1, null, file);

        assertEquals(777L, job.id());
        assertEquals("VALIDATION_QUEUED", job.status());
        var captor = ArgumentCaptor.forClass(SchoolImportWorker.JobQueued.class);
        verify(events).publishEvent(captor.capture());
        assertEquals(1000L, captor.getValue().schoolId());
        assertEquals(777L, captor.getValue().jobId());
    }
}
