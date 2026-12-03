package com.school.erp.service.importing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.superadmin.EntitlementService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SchoolImportPostgresTest {
    @Test
    void importsFourDatasetsAndEnforcesTenantScopeAndAtomicConfirmation() {
        String url = System.getenv("SCHOOL_IMPORT_TEST_JDBC");
        assumeTrue(url != null && url.matches("jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/schooly_import_test"),
                "Set SCHOOL_IMPORT_TEST_JDBC to a disposable, loopback schooly_import_test database");
        var source = new DriverManagerDataSource(url, "import_test", "");
        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(source);
        var manager = new DataSourceTransactionManager(source);
        var tx = new TransactionTemplate(manager);
        var savepoint = new TransactionTemplate(manager);
        savepoint.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        tx.executeWithoutResult(transaction -> {
            transaction.setRollbackOnly();
            var auth = mock(AuthContextService.class);
            var entitlements = mock(EntitlementService.class);
            when(entitlements.getMaxAllowedStudents(anyLong())).thenReturn(100);
            when(entitlements.hasModuleAccess(anyLong(), anyString())).thenReturn(true);
            var service = new SchoolImportService(auth, jdbc, new ObjectMapper(),
                    new StudentPlacementImport(jdbc, entitlements, new NumberSequence(jdbc)), entitlements,
                    new SchoolMasterImport(jdbc, mock(com.school.erp.service.academic.AcademicService.class), new NumberSequence(jdbc)), new GuardianImport(jdbc));
            var queue = new SchoolImportQueue(jdbc);
            long school = school(jdbc, "import-probe-a");
            long otherSchool = school(jdbc, "import-probe-b");
            long admin = actor(jdbc, "971000001", school, "role_school_admin_global");
            long operator = actor(jdbc, "971000002", null, "role_super_admin_global");
            long year = jdbc.queryForObject("""
                    INSERT INTO academic_years (school_id, name, display_name, status)
                    VALUES (?, '2026', '2026–27', 'ACTIVE') RETURNING id
                    """, Long.class, school);
            when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(operator, null, UserRole.SUPER_ADMIN));
            var queuedClasses = stage(service, school, "CLASSES_AND_SECTIONS", null, """
                    class_name,grade,section_name,room_number,capacity
                    Grade 7,7,A,,40
                    Grade 7,7,B,,40
                    """);
            assertEquals("VALIDATION_QUEUED", queuedClasses.status());
            assertNull(queuedClasses.preview());
            assertEquals(0L, count(jdbc, "class", school));
            var abandoned = queue.claim().orElseThrow();
            assertTrue(queue.claim().isEmpty(), "A valid lease fences other workers");
            jdbc.update("UPDATE data_import_jobs SET lease_until = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE job_id = ?",
                    queuedClasses.id());
            var recovered = queue.claim().orElseThrow();
            assertEquals(abandoned.jobId(), recovered.jobId());
            assertEquals(2, recovered.attempt());
            service.processQueued(school, queuedClasses.id(), abandoned.token());
            assertEquals("VALIDATION_QUEUED", service.get(school, queuedClasses.id()).status());
            service.processQueued(school, queuedClasses.id(), recovered.token());
            var classes = service.get(school, queuedClasses.id());
            assertEquals(2, classes.preview().creates());
            when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(admin, school, UserRole.ADMIN));
            assertEquals(classes.id(), service.history(school, 0).items().get(0).id());
            assertThrows(ForbiddenException.class, () -> service.get(otherSchool, classes.id()));
            assertThrows(ConflictException.class, () -> service.confirm(school, classes.id(), "wrong-revision"));
            confirm(service, queue, school, classes);
            confirm(service, queue, school, classes);
            assertEquals(1L, count(jdbc, "class", school));
            assertEquals(2L, count(jdbc, "sections", school));
            assertEquals(admin, jdbc.queryForObject("SELECT confirmed_by FROM data_import_jobs WHERE job_id = ?",
                    Long.class, classes.id()));

            var failing = upload(service, queue, school, "CLASSES_AND_SECTIONS", null, """
                    class_name,grade,section_name,room_number,capacity
                    Grade 8,8,A,,101
                    """);
            jdbc.execute("ALTER TABLE sections ADD CONSTRAINT test_import_fault CHECK (capacity < 100)");
            assertEquals("COMMIT_QUEUED", service.confirm(school, failing.id(), failing.preview().revision()).status());
            var fault = queue.claim().orElseThrow();
            assertThrows(DataIntegrityViolationException.class, () -> savepoint.executeWithoutResult(
                    nested -> service.processQueued(school, fault.jobId(), fault.token())));
            assertEquals(1L, count(jdbc, "class", school), "The class insertion must roll back with the section failure");
            queue.recordFailure(fault, false, "Import failed.");
            assertEquals("FAILED", service.get(school, failing.id()).status());
            assertEquals(0, service.rows(school, failing.id(), 0, false).items().size());

            var staff = upload(service, queue, school, "STAFF_PROFILES", null, """
                    staff_code,first_name,last_name,department,designation,joining_date,phone,email
                    EMP-001,Nisha,Shah,,,2026-06-01,,
                    """);
            confirm(service, queue, school, staff);
            assertEquals(1L, count(jdbc, "staff", school));
            assertNull(jdbc.queryForObject("SELECT user_id FROM staff WHERE school_id = ?", Long.class, school));

            String studentHeader = "admission_no,first_name,last_name,date_of_birth,gender,admission_date,class_name,section_name,guardian_name,guardian_relation,guardian_phone,guardian_email,guardian_occupation,roll_number,blood_group,religion,nationality,previous_school,address,permanent_address\n";
            String firstStudent = "0001,Asha,Shah,2013-04-12,Female,2026-06-01,Grade 7,A,Rani Shah,MOTHER,9876543210,rani@example.test,Teacher,,,,,,,\n";
            var blocked = upload(service, queue, school, "STUDENTS_AND_PLACEMENTS", year, studentHeader + firstStudent
                    + "0002,Amit,Shah,,,,Grade 7,C,,,,,,,,,,,,\n");
            assertEquals("BLOCKED", blocked.status());
            assertEquals(1, service.rows(school, blocked.id(), 0, true).items().size());
            assertThrows(ConflictException.class, () -> confirm(service, queue, school, blocked));
            assertEquals(0L, count(jdbc, "student", school));
            String students = studentHeader + firstStudent + "0002,Amit,Shah,,,,Grade 7,B,,,,,,,,,,,,\n";
            var valid = upload(service, queue, school, "STUDENTS_AND_PLACEMENTS", year, students);
            assertEquals(valid.id(), stage(service, school, "STUDENTS_AND_PLACEMENTS", year, students).id());
            var stale = upload(service, queue, school, "STUDENTS_AND_PLACEMENTS", year, students + "\n");
            confirm(service, queue, school, valid);
            assertEquals("COMMIT_QUEUED", service.confirm(school, stale.id(), stale.preview().revision()).status());
            var outdated = queue.claim().orElseThrow();
            assertThrows(ConflictException.class, () -> service.processQueued(school, outdated.jobId(), outdated.token()));
            queue.recordFailure(outdated, false, "School records changed since preview.");
            assertEquals("FAILED", service.get(school, stale.id()).status());
            assertEquals(2L, count(jdbc, "student", school));
            assertEquals("COMPLETED_NO_CHANGES", upload(service, queue, school, "STUDENTS_AND_PLACEMENTS", year, students).status());
            var possibleDuplicate = upload(service, queue, school, "STUDENTS_AND_PLACEMENTS", year,
                    studentHeader + "0003,ASHA,Shah,2013-04-12,Female,2026-06-01,Grade 7,A,,,,,,,,,,,,\n");
            assertEquals("BLOCKED", possibleDuplicate.status());
            assertTrue(service.rows(school, possibleDuplicate.id(), 0, true).items().get(0).message()
                    .contains("different admission number"));
            service.discard(school, possibleDuplicate.id());


            assertEquals("Rani Shah", jdbc.queryForObject(
                    "SELECT guardian_name FROM student WHERE school_id = ? AND admission_no = '0001'", String.class, school));
            assertEquals("MOTHER", jdbc.queryForObject(
                    "SELECT guardian_relation FROM student WHERE school_id = ? AND admission_no = '0001'", String.class, school));
            assertEquals(0L, jdbc.queryForObject("""
                    SELECT count(*) FROM student_parents p JOIN student s ON s.id = p.student_id WHERE s.school_id = ?
                    """, Long.class, school));
            var revoked = stage(service, school, "STAFF_PROFILES", null, """
                    staff_code,first_name,last_name,department,designation,joining_date,phone,email
                    EMP-002,Amar,Shah,,,,,
                    """);
            jdbc.update("UPDATE user_role_mappings SET is_active = false WHERE user_id = ?", admin);
            var unauthorized = queue.claim().orElseThrow();
            assertEquals(revoked.id(), unauthorized.jobId());
            assertThrows(ForbiddenException.class, () -> service.processQueued(school, unauthorized.jobId(), unauthorized.token()));
            queue.recordFailure(unauthorized, false, "Administrator access was revoked.");
            assertEquals(1L, count(jdbc, "staff", school));

            when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(operator, null, UserRole.SUPER_ADMIN));
            assertThrows(ResourceNotFoundException.class, () -> service.get(otherSchool, valid.id()));

            var retryJob = stage(service, school, "CLASSES_AND_SECTIONS", null, """
                    class_name,grade,section_name,room_number,capacity
                    Grade 9,9,A,,40
                    """);
            var firstAttempt = queue.claim().orElseThrow();
            assertEquals(retryJob.id(), firstAttempt.jobId());
            queue.recordFailure(firstAttempt, true, "Temporary database issue.");
            assertTrue(queue.claim().isEmpty(), "Retry waits for the backoff");
            jdbc.update("UPDATE data_import_jobs SET next_attempt_at = CURRENT_TIMESTAMP WHERE job_id = ?", retryJob.id());
            var secondAttempt = queue.claim().orElseThrow();
            assertEquals(2, secondAttempt.attempt());
            service.processQueued(school, secondAttempt.jobId(), secondAttempt.token());
            assertEquals("READY_TO_CONFIRM", service.get(school, retryJob.id()).status());
            jdbc.update("UPDATE data_import_jobs SET expires_at = CURRENT_TIMESTAMP - INTERVAL '1 second' WHERE job_id = ?",
                    retryJob.id());
            new ImportRetention(jdbc).purgeExpiredStaging();
            assertEquals("EXPIRED", service.get(school, retryJob.id()).status());
            assertNull(jdbc.queryForObject("SELECT staged_rows FROM data_import_jobs WHERE job_id = ?",
                    String.class, retryJob.id()));

            var maxFile = new StringBuilder("class_name,grade,section_name,room_number,capacity\n");
            for (int row = 1; row <= 5_000; row++) {
                maxFile.append("Synthetic Grade 10,10,Section ").append(row).append(",,40\n");
            }
            var large = upload(service, queue, school, "CLASSES_AND_SECTIONS", null, maxFile.toString());
            assertEquals(5_000, large.preview().creates());
            assertEquals(5_000, large.preview().recordsToCreate().get("sections"));
            confirm(service, queue, school, large);
            assertEquals(5_002L, count(jdbc, "sections", school));

        });
    }

    private long school(JdbcTemplate jdbc, String code) {
        return jdbc.queryForObject("INSERT INTO schools (name, code, status) VALUES (?, ?, 'ACTIVE') RETURNING id",
                Long.class, code, code);
    }

    private long actor(JdbcTemplate jdbc, String phone, Long school, String role) {
        long user = jdbc.queryForObject("INSERT INTO users (phone, status) VALUES (?, 'ACTIVE') RETURNING id", Long.class, phone);
        jdbc.update("INSERT INTO user_role_mappings (school_id, user_id, role_id) VALUES (?, ?, ?)", school, user, role);
        return user;
    }

    private SchoolImportService.Job stage(SchoolImportService service, long school, String dataset, Long year, String csv) {
        return service.upload(school, dataset, dataset.equals("STUDENTS_AND_PLACEMENTS") ? 3 : 1, year, new MockMultipartFile("file", "pilot.csv",
                "text/csv", csv.getBytes(StandardCharsets.UTF_8)));
    }

    private SchoolImportService.Job upload(SchoolImportService service, SchoolImportQueue queue, long school,
                                           String dataset, Long year, String csv) {
        var staged = stage(service, school, dataset, year, csv);
        process(service, queue, staged.id());
        return service.get(school, staged.id());
    }

    private void confirm(SchoolImportService service, SchoolImportQueue queue, long school, SchoolImportService.Job job) {
        var result = service.confirm(school, job.id(), job.preview().revision());
        if (result.status().equals("COMMIT_QUEUED")) {
            assertEquals("COMMIT_QUEUED", service.confirm(school, job.id(), job.preview().revision()).status());
            process(service, queue, job.id());
        }
        assertEquals("COMPLETED", service.get(school, job.id()).status());
    }

    private void process(SchoolImportService service, SchoolImportQueue queue, long jobId) {
        var claimed = queue.claim().orElseThrow();
        assertEquals(jobId, claimed.jobId());
        service.processQueued(claimed.schoolId(), claimed.jobId(), claimed.token());
    }

    private long count(JdbcTemplate jdbc, String table, long school) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE school_id = ?", Long.class, school);
    }
}
