package com.school.erp.service.importing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.service.superadmin.EntitlementService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class SchoolImportService {
    private static final String STUDENTS = "STUDENTS_AND_PLACEMENTS";
    private static final String ADMISSION_ENQUIRIES = "ADMISSION_ENQUIRIES";
    private static final String LIBRARY_BOOKS = "LIBRARY_BOOKS";
    private static final List<String> STUDENT_HEADERS = List.of("admission_no", "first_name", "last_name",
            "date_of_birth", "gender", "admission_date",
            "guardian_name", "guardian_relation", "guardian_phone", "guardian_email", "guardian_occupation",
            "roll_number", "blood_group", "religion", "nationality", "previous_school", "address", "permanent_address");
    private static final List<String> STUDENT_OPTIONAL_HEADERS = List.of("class_name", "section_name");

    private final AuthContextService auth;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final StudentPlacementImport students;
    private final EntitlementService entitlements;
    private final SchoolMasterImport masters;
    private final GuardianImport guardians;
    private final FrontOfficeImport frontOffice;
    private final LibraryBookImport libraryBooks;
    private final ObjectProvider<AuthorizationService> authorizationServiceProvider;
    private final ApplicationEventPublisher events;

    @Autowired
    public SchoolImportService(AuthContextService auth, JdbcTemplate jdbc, ObjectMapper json,
                               StudentPlacementImport students, EntitlementService entitlements,
                               SchoolMasterImport masters, GuardianImport guardians,
                               FrontOfficeImport frontOffice, LibraryBookImport libraryBooks,
                               ObjectProvider<AuthorizationService> authorizationServiceProvider,
                               ApplicationEventPublisher events) {
        this.auth = auth;
        this.jdbc = jdbc;
        this.json = json;
        this.students = students;
        this.entitlements = entitlements;
        this.masters = masters;
        this.guardians = guardians;
        this.frontOffice = frontOffice;
        this.libraryBooks = libraryBooks;
        this.authorizationServiceProvider = authorizationServiceProvider;
        this.events = events;
    }

    public SchoolImportService(AuthContextService auth, JdbcTemplate jdbc, ObjectMapper json,
                               StudentPlacementImport students, EntitlementService entitlements,
                               SchoolMasterImport masters, GuardianImport guardians,
                               ApplicationEventPublisher events) {
        this(auth, jdbc, json, students, entitlements, masters, guardians,
                new FrontOfficeImport(jdbc), new LibraryBookImport(jdbc), null, events);
    }

    public SchoolImportService(AuthContextService auth, JdbcTemplate jdbc, ObjectMapper json,
                               StudentPlacementImport students, EntitlementService entitlements,
                               SchoolMasterImport masters, GuardianImport guardians) {
        this(auth, jdbc, json, students, entitlements, masters, guardians, event -> {});
    }

    @org.springframework.beans.factory.annotation.Value("${app.school-import.enabled:false}")
    private boolean enabled = true;
    @org.springframework.beans.factory.annotation.Value("${app.school-import.allowed-schools:}")
    private String allowedSchools = "";

    private static final List<Dataset> DATASETS = List.of(
            new Dataset("CLASSES_AND_SECTIONS", 1, List.of("class_name", "grade", "section_name", "room_number", "capacity")),
            new Dataset("SUBJECTS", 1, List.of("subject_name", "type", "credits", "grade_level")),
            new Dataset("STAFF_PROFILES", 1, List.of("staff_code", "first_name", "last_name", "department", "designation",
                    "joining_date", "phone", "email")),
            new Dataset(STUDENTS, 3, STUDENT_HEADERS),
            new Dataset("GUARDIANS_AND_LINKS", 1, List.of("source_guardian_id", "guardian_name", "phone", "email",
                    "student_admission_no", "relationship", "is_primary")),
            new Dataset(ADMISSION_ENQUIRIES, 1, FrontOfficeImport.HEADERS),
            new Dataset(LIBRARY_BOOKS, 1, LibraryBookImport.HEADERS));

    public record Dataset(String code, int version, List<String> headers) {}
    public record RowResult(long row, String action, String field, String message, String reference) {
        RowResult(long row, String action, String field, String message) {
            this(row, action, field, message, null);
        }
    }
    public record Preview(String revision, int total, int creates, int matches, int blocked, Map<String, Integer> recordsToCreate) {
        public Preview {
            recordsToCreate = recordsToCreate == null ? Map.of() : Map.copyOf(recordsToCreate);
        }
    }
    public record Job(long id, String dataset, String status, Preview preview, Long academicYearId, String message,
                      Long targetClassId, Long targetSectionId, String targetRoleId) {
        public Job(long id, String dataset, String status, Preview preview, Long academicYearId, String message) {
            this(id, dataset, status, preview, academicYearId, message, null, null, null);
        }
    }
    public record Page<T>(List<T> items, int offset, boolean hasMore) {}
    record Plan(Preview preview, List<RowResult> results, Runnable apply) {}
    private record Stored(Job job, String stagedRows, boolean hasStaging, boolean expired, Long uploader, Long confirmer,
                          String queuedRole, String digest, UUID lease) {}

    public record GuardianContact(long id, String name, String phone, String email, String relationship, boolean primary) {}

    @Transactional(readOnly = true)
    public List<GuardianContact> guardianContacts(long schoolId, long studentId) {
        authorize(schoolId, auth.requireCurrentUser(), false);
        return jdbc.query("""
                SELECT g.id, g.name, g.phone, g.email, l.relationship, l.is_primary
                FROM school_guardian_students l
                JOIN school_guardians g ON g.id = l.guardian_id AND g.school_id = l.school_id
                WHERE l.school_id = ? AND l.student_id = ?
                ORDER BY l.is_primary DESC, g.name, g.id
                """, (rs, n) -> new GuardianContact(rs.getLong(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getBoolean(6)), schoolId, studentId);
    }

    @Transactional(readOnly = true)
    public List<Dataset> datasets(long schoolId) {
        var actor = auth.requireCurrentUser();
        if (isAdminActor(schoolId, actor)) {
            authorize(schoolId, actor, true, null);
            return DATASETS.stream().filter(item -> !item.code().equals("GUARDIANS_AND_LINKS"))
                    .filter(item -> entitlements.hasModuleAccess(schoolId, module(item.code()))).toList();
        }
        checkSchoolAndImportAvailability(schoolId, actor, true);
        var permitted = DATASETS.stream()
                .filter(item -> !item.code().equals("GUARDIANS_AND_LINKS"))
                .filter(item -> hasDelegatedPermission(schoolId, actor, item.code()))
                .filter(item -> entitlements.hasModuleAccess(schoolId, module(item.code())))
                .toList();
        if (permitted.isEmpty()) {
            throw new ForbiddenException("You do not have access to this school's imports.");
        }
        return permitted;
    }

    @Transactional
    public Job upload(long schoolId, String dataset, int version, Long yearId, MultipartFile file) {
        return upload(schoolId, dataset, version, yearId, null, null, null, file);
    }

    @Transactional
    public Job upload(long schoolId, String dataset, int version, Long yearId,
                      Long targetClassId, Long targetSectionId, String targetRoleId, MultipartFile file) {
        var actor = auth.requireCurrentUser();
        authorize(schoolId, actor, true, dataset);
        var template = DATASETS.stream().filter(item -> !item.code().equals("GUARDIANS_AND_LINKS"))
                .filter(item -> item.code().equals(dataset) && item.version() == version)
                .findFirst().orElseThrow(() -> new BadRequestException("Choose a supported import template and version."));
        entitlements.enforceModuleAccess(schoolId, module(dataset));
        if (STUDENTS.equals(dataset) != (yearId != null)) {
            throw new BadRequestException("Only student imports require an academic year.");
        }
        String normalizedRoleId = (targetRoleId == null || targetRoleId.isBlank()) ? null : targetRoleId.strip();
        validateUploadScope(schoolId, dataset, targetClassId, targetSectionId, normalizedRoleId);
        var csv = SchoolImportCsv.parse(file, template.headers(),
                STUDENTS.equals(dataset) ? STUDENT_OPTIONAL_HEADERS : List.of());
        var matchingJob = matchingDraft(schoolId, dataset, version, yearId, targetClassId, targetSectionId, normalizedRoleId, csv.digest());
        if (matchingJob != null) {
            return matchingJob;
        }
        lockSchool(schoolId);
        matchingJob = matchingDraft(schoolId, dataset, version, yearId, targetClassId, targetSectionId, normalizedRoleId, csv.digest());
        if (matchingJob != null) {
            return matchingJob;
        }
        Integer pending = jdbc.queryForObject("""
                SELECT count(*) FROM data_import_jobs
                WHERE school_id = ? AND staged_rows IS NOT NULL AND expires_at > CURRENT_TIMESTAMP
                """, Integer.class, schoolId);
        if (pending != null && pending >= 5) {
            throw new ConflictException("This school has five active drafts. Discard one or wait for it to expire.");
        }
        Long id = jdbc.queryForObject("""
                INSERT INTO data_import_jobs (school_id, category, file_name, status, template_version,
                    academic_year_id, target_class_id, target_section_id, target_role_id,
                    uploaded_by, source_digest, staged_rows, expires_at,
                    total_records, queued_role, next_attempt_at)
                VALUES (?, ?, ?, 'VALIDATION_QUEUED', ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP + INTERVAL '24 hours',
                    ?, ?, CURRENT_TIMESTAMP) RETURNING job_id
                """, Long.class, schoolId, dataset, dataset + "_v" + version + ".csv", version, yearId,
                targetClassId, targetSectionId, normalizedRoleId,
                actor.userId(), csv.digest(), encode(csv.rows()), csv.rows().size(), actor.role().name());
        events.publishEvent(new SchoolImportWorker.JobQueued(schoolId, id));
        return new Job(id, dataset, "VALIDATION_QUEUED", null, yearId, null, targetClassId, targetSectionId, normalizedRoleId);
    }

    private void validateUploadScope(long schoolId, String dataset, Long classId, Long sectionId, String roleId) {
        boolean hasClass = classId != null;
        boolean hasSection = sectionId != null;
        if (STUDENTS.equals(dataset)) {
            if (hasClass != hasSection) {
                throw new BadRequestException("Select both a class and a section for class-wise student import.");
            }
            if (hasClass) {
                Integer count = jdbc.queryForObject("""
                        SELECT count(*) FROM sections s
                        JOIN class c ON c.id = s.class_id AND c.school_id = s.school_id
                        WHERE s.school_id = ? AND c.id = ? AND s.id = ?
                        """, Integer.class, schoolId, classId, sectionId);
                if (count == null || count != 1) {
                    throw new BadRequestException("Selected class and section do not exist together in this school.");
                }
            }
        } else if (hasClass || hasSection) {
            throw new BadRequestException("Class and section scope is only supported for student imports.");
        }
        if ("STAFF_PROFILES".equals(dataset)) {
            if (roleId != null) {
                Integer count = jdbc.queryForObject("""
                        SELECT count(*) FROM roles
                        WHERE id = ? AND is_active = true
                          AND (school_id IS NULL OR school_id = ?)
                          AND upper(archetype) IN ('STAFF', 'SCHOOL_ADMIN')
                        """, Integer.class, roleId, schoolId);
                if (count == null || count != 1) {
                    throw new BadRequestException("Selected role is not active or not valid for staff imports in this school.");
                }
            }
        } else if (roleId != null) {
            throw new BadRequestException("Role scope is only supported for staff imports.");
        }
    }

    private Job matchingDraft(long schoolId, String dataset, int version, Long yearId,
                              Long targetClassId, Long targetSectionId, String targetRoleId, String digest) {
        return jdbc.query("""
                SELECT job_id, category, status, academic_year_id, target_class_id, target_section_id, target_role_id,
                    preview_data, work_message, false AS expired
                FROM data_import_jobs
                WHERE school_id = ? AND category = ? AND template_version = ? AND source_digest = ?
                  AND academic_year_id IS NOT DISTINCT FROM CAST(? AS bigint)
                  AND target_class_id IS NOT DISTINCT FROM CAST(? AS bigint)
                  AND target_section_id IS NOT DISTINCT FROM CAST(? AS bigint)
                  AND target_role_id IS NOT DISTINCT FROM CAST(? AS varchar)
                  AND expires_at > CURRENT_TIMESTAMP
                  AND status IN ('VALIDATION_QUEUED', 'READY_TO_CONFIRM', 'COMMIT_QUEUED')
                ORDER BY job_id DESC LIMIT 1
                """, (rs, row) -> mapJob(rs), schoolId, dataset, version, digest, yearId,
                targetClassId, targetSectionId, targetRoleId)
                .stream().findFirst().orElse(null);
    }

    private void validateQueued(long schoolId, Stored stored, List<Map<String, String>> rows) {
        var job = stored.job();
        long id = job.id();
        var template = DATASETS.stream().filter(item -> item.code().equals(job.dataset())).findFirst().orElseThrow();
        var plan = plan(schoolId, job.dataset(), job.academicYearId(), job.targetClassId(), job.targetSectionId(),
                job.targetRoleId(), rows, stored.digest());
        var preview = plan.preview();
        String status = preview.blocked() > 0 ? "BLOCKED"
                : preview.creates() == 0 ? "COMPLETED_NO_CHANGES" : "READY_TO_CONFIRM";
        boolean terminal = status.equals("COMPLETED_NO_CHANGES");
        jdbc.update("""
                UPDATE data_import_jobs SET status = ?, preview_data = ?,
                    staged_rows = CASE WHEN ? THEN NULL ELSE staged_rows END,
                    successful_records = ?, failed_records = ?, updated_at = CURRENT_TIMESTAMP,
                    lease_token = NULL, lease_until = NULL, next_attempt_at = NULL, work_message = NULL
                WHERE job_id = ?
                """, status, encode(preview), terminal, terminal ? preview.matches() : 0, preview.blocked(), id);
        if (!terminal) {
            var reviewRows = new java.util.ArrayList<RowResult>();
            for (int index = 0; index < plan.results().size(); index++) {
                var result = plan.results().get(index);
                String reference = rows.get(index).get(template.headers().get(0));
                reviewRows.add(new RowResult(result.row(), result.action(), result.field(), result.message(), reference));
            }
            jdbc.batchUpdate("""
                    INSERT INTO data_import_review_rows (job_id, row_number, action, field, message, record_reference)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, reviewRows, 200, (statement, row) -> {
                statement.setLong(1, id);
                statement.setLong(2, row.row());
                statement.setString(3, row.action());
                statement.setString(4, row.field());
                statement.setString(5, row.message());
                statement.setString(6, row.reference());
            });
        }
    }

    @Transactional(readOnly = true)
    public Page<Job> history(long schoolId, int offset) {
        return history(schoolId, offset, null);
    }

    @Transactional(readOnly = true)
    public Page<Job> history(long schoolId, int offset, String dataset) {
        var actor = auth.requireCurrentUser();
        if (dataset != null && DATASETS.stream().noneMatch(item -> item.code().equals(dataset))) {
            throw new BadRequestException("Choose a supported import dataset.");
        }
        String[] available;
        if (isAdminActor(schoolId, actor)) {
            authorize(schoolId, actor, true, dataset);
            available = DATASETS.stream().filter(item -> entitlements.hasModuleAccess(schoolId, module(item.code())))
                    .map(Dataset::code).toArray(String[]::new);
        } else {
            authorize(schoolId, actor, true, dataset);
            available = DATASETS.stream()
                    .filter(item -> hasDelegatedPermission(schoolId, actor, item.code()))
                    .filter(item -> entitlements.hasModuleAccess(schoolId, module(item.code())))
                    .map(Dataset::code).toArray(String[]::new);
            if (available.length == 0) {
                throw new ForbiddenException("You do not have access to this school's imports.");
            }
        }
        int start = Math.max(0, offset);
        var records = jdbc.query("""
                SELECT job_id, category, status, academic_year_id, target_class_id, target_section_id, target_role_id,
                    preview_data, work_message, expires_at <= CURRENT_TIMESTAMP AS expired
                FROM data_import_jobs
                WHERE school_id = ? AND template_version IS NOT NULL AND category = ANY(?)
                  AND (CAST(? AS varchar) IS NULL OR category = ?)
                ORDER BY job_id DESC LIMIT 51 OFFSET ?
                """, statement -> {
            statement.setLong(1, schoolId);
            statement.setArray(2, statement.getConnection().createArrayOf("varchar", available));
            statement.setString(3, dataset);
            statement.setString(4, dataset);
            statement.setInt(5, start);
        }, (rs, row) -> mapJob(rs));
        return page(records, start);
    }

    @Transactional(readOnly = true)
    public Job get(long schoolId, long jobId) {
        var actor = auth.requireCurrentUser();
        if (isAdminActor(schoolId, actor)) {
            authorize(schoolId, actor, true, null);
        } else {
            checkSchoolAndImportAvailability(schoolId, actor, true);
        }
        var job = requireJob(schoolId, jobId, false).job();
        authorize(schoolId, actor, true, job.dataset());
        entitlements.enforceModuleAccess(schoolId, module(job.dataset()));
        return job;
    }

    @Transactional(readOnly = true)
    public Page<RowResult> rows(long schoolId, long jobId, int offset, boolean errorsOnly) {
        var actor = auth.requireCurrentUser();
        if (isAdminActor(schoolId, actor)) {
            authorize(schoolId, actor, true, null);
        } else {
            checkSchoolAndImportAvailability(schoolId, actor, true);
        }
        var stored = requireJob(schoolId, jobId, false);
        authorize(schoolId, actor, true, stored.job().dataset());
        entitlements.enforceModuleAccess(schoolId, module(stored.job().dataset()));
        int start = Math.max(0, offset);
        if (stored.expired() || !stored.hasStaging()) {
            return new Page<>(List.of(), start, false);
        }
        // Read the stored review so concurrent changes cannot silently alter its contents.
        var results = jdbc.query("""
                SELECT row_number, action, field, message, record_reference FROM data_import_review_rows
                WHERE job_id = ? AND (? = false OR action = 'BLOCK')
                ORDER BY row_number LIMIT 51 OFFSET ?
                """, (rs, row) -> new RowResult(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5)),
                jobId, errorsOnly, start);
        return page(results, start);
    }

    @Transactional
    public Job confirm(long schoolId, long jobId, String revision) {
        var actor = auth.requireCurrentUser();
        if (isAdminActor(schoolId, actor)) {
            authorize(schoolId, actor, true, null);
        } else {
            checkSchoolAndImportAvailability(schoolId, actor, true);
        }
        var observed = requireJob(schoolId, jobId, false).job();
        authorize(schoolId, actor, true, observed.dataset());
        entitlements.enforceModuleAccess(schoolId, module(observed.dataset()));
        requireRevision(observed, revision);
        if (confirmationAccepted(observed)) {
            return observed;
        }
        lockSchool(schoolId);
        var stored = requireJob(schoolId, jobId, true);
        var job = stored.job();
        requireRevision(job, revision);
        if (confirmationAccepted(job)) {
            return job;
        }
        if (!job.status().equals("READY_TO_CONFIRM") || stored.expired() || stored.stagedRows() == null) {
            throw new ConflictException("This import cannot be confirmed. Upload a new file.");
        }
        jdbc.update("""
                UPDATE data_import_jobs SET status = 'COMMIT_QUEUED', confirmed_by = ?, queued_role = ?,
                    work_attempts = 0, next_attempt_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
                WHERE job_id = ?
                """, actor.userId(), actor.role().name(), jobId);
        events.publishEvent(new SchoolImportWorker.JobQueued(schoolId, jobId));
        return new Job(jobId, job.dataset(), "COMMIT_QUEUED", job.preview(), job.academicYearId(), null,
                job.targetClassId(), job.targetSectionId(), job.targetRoleId());
    }

    private void requireRevision(Job job, String revision) {
        if (job.preview() == null || !job.preview().revision().equals(revision)) {
            throw new ConflictException("The import preview has changed.");
        }
    }

    private boolean confirmationAccepted(Job job) {
        return List.of("COMMIT_QUEUED", "COMPLETED", "COMPLETED_NO_CHANGES").contains(job.status());
    }

    @Transactional(timeout = 60)
    public void processQueued(long schoolId, long jobId, UUID lease) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)",
                Boolean.class, SchoolImportQueue.QUEUE_LOCK_KEY))) {
            throw new ImportSchoolBusyException();
        }
        lockSchool(schoolId);
        var stored = requireJob(schoolId, jobId, true);
        var job = stored.job();
        if (!lease.equals(stored.lease()) || stored.expired() || stored.stagedRows() == null) {
            return;
        }
        boolean validate = job.status().equals("VALIDATION_QUEUED");
        if (!validate && !job.status().equals("COMMIT_QUEUED")) {
            return;
        }
        UserRole role = UserRole.valueOf(stored.queuedRole());
        var actor = new AuthenticatedUser(validate ? stored.uploader() : stored.confirmer(),
                role == UserRole.SUPER_ADMIN ? null : schoolId, role, null);
        authorize(schoolId, actor, true, job.dataset());
        entitlements.enforceModuleAccess(schoolId, module(job.dataset()));
        List<Map<String, String>> rows = decode(stored.stagedRows(), new TypeReference<>() {});
        if (validate) {
            validateQueued(schoolId, stored, rows);
            return;
        }

        var plan = plan(schoolId, job.dataset(), job.academicYearId(), job.targetClassId(), job.targetSectionId(),
                job.targetRoleId(), rows, stored.digest());
        if (!job.preview().revision().equals(plan.preview().revision())) {
            throw new ConflictException("School records changed since preview. Upload the file again.");
        }
        plan.apply().run();
        jdbc.update("DELETE FROM data_import_review_rows WHERE job_id = ?", jobId);
        jdbc.update("""
                UPDATE data_import_jobs SET status = 'COMPLETED', staged_rows = NULL,
                    successful_records = ?, updated_at = CURRENT_TIMESTAMP,
                    lease_token = NULL, lease_until = NULL, next_attempt_at = NULL, work_message = NULL
                WHERE job_id = ?
                """, job.preview().creates() + job.preview().matches(), jobId);
    }

    @Transactional
    public Job discard(long schoolId, long jobId) {
        var actor = auth.requireCurrentUser();
        if (isAdminActor(schoolId, actor)) {
            authorize(schoolId, actor, true, null);
        } else {
            checkSchoolAndImportAvailability(schoolId, actor, true);
        }
        var previewJob = requireJob(schoolId, jobId, false).job();
        authorize(schoolId, actor, true, previewJob.dataset());
        lockSchool(schoolId);
        var stored = requireJob(schoolId, jobId, true);
        var job = stored.job();
        entitlements.enforceModuleAccess(schoolId, module(job.dataset()));
        if (job.status().equals("DISCARDED")) {
            return job;
        }
        if (!List.of("VALIDATION_QUEUED", "READY_TO_CONFIRM", "BLOCKED").contains(job.status())) {
            throw new ConflictException("Only a draft import can be discarded.");
        }
        jdbc.update("DELETE FROM data_import_review_rows WHERE job_id = ?", jobId);
        jdbc.update("""
                UPDATE data_import_jobs SET status = 'DISCARDED', staged_rows = NULL, updated_at = CURRENT_TIMESTAMP,
                    lease_token = NULL, lease_until = NULL, next_attempt_at = NULL
                WHERE job_id = ?
                """, jobId);
        return new Job(job.id(), job.dataset(), "DISCARDED", job.preview(), job.academicYearId(), null,
                job.targetClassId(), job.targetSectionId(), job.targetRoleId());
    }

    private void lockSchool(long schoolId) {
        try {
            String status = jdbc.queryForObject("SELECT status FROM schools WHERE id = ? FOR UPDATE NOWAIT",
                    String.class, schoolId);
            if (!"ACTIVE".equalsIgnoreCase(status)) {
                throw new ForbiddenException("Imports are available for activated schools.");
            }
        } catch (CannotAcquireLockException ex) {
            throw new ImportSchoolBusyException();
        }
    }

    private Plan plan(long schoolId, String dataset, Long yearId, Long targetClassId, Long targetSectionId,
                      String targetRoleId, List<Map<String, String>> rows, String digest) {
        if (!STUDENTS.equals(dataset) && yearId != null) {
            throw new BadRequestException("This import uses school scope. Remove the academic year.");
        }
        return switch (dataset) {
            case STUDENTS -> students.plan(schoolId, yearId, targetClassId, targetSectionId, rows, digest);
            case "CLASSES_AND_SECTIONS" -> masters.classes(schoolId, rows, digest);
            case "SUBJECTS" -> masters.subjects(schoolId, rows, digest);
            case "STAFF_PROFILES" -> masters.staff(schoolId, targetRoleId, rows, digest);
            case "GUARDIANS_AND_LINKS" -> guardians.plan(schoolId, rows, digest);
            case ADMISSION_ENQUIRIES -> frontOffice.enquiries(schoolId, rows, digest);
            case LIBRARY_BOOKS -> libraryBooks.books(schoolId, rows, digest);
            default -> throw new BadRequestException("Choose a supported import dataset.");
        };
    }

    private String module(String dataset) {
        return switch (dataset) {
            case STUDENTS, "GUARDIANS_AND_LINKS" -> "STUDENT_INFO";
            case "CLASSES_AND_SECTIONS", "SUBJECTS" -> "ACADEMICS";
            case "STAFF_PROFILES" -> "STAFF_HR";
            case ADMISSION_ENQUIRIES -> "FRONT_OFFICE";
            case LIBRARY_BOOKS -> "LIBRARY";
            default -> throw new BadRequestException("Choose a supported import dataset.");
        };
    }

    private String delegatedPermission(String dataset) {
        return switch (dataset) {
            case ADMISSION_ENQUIRIES -> "front_office.admission_enquiry.view";
            case LIBRARY_BOOKS -> "library.book.edit";
            default -> null;
        };
    }

    private boolean isAdminActor(long schoolId, AuthenticatedUser actor) {
        boolean operator = actor.role() == UserRole.SUPER_ADMIN;
        boolean schoolAdmin = actor.role() == UserRole.ADMIN && Long.valueOf(schoolId).equals(actor.schoolId());
        return actor.impersonatorId() == null && (operator || schoolAdmin);
    }

    private boolean hasDelegatedPermission(long schoolId, AuthenticatedUser actor, String dataset) {
        if (actor.impersonatorId() != null || !Long.valueOf(schoolId).equals(actor.schoolId())) {
            return false;
        }
        String permission = delegatedPermission(dataset);
        if (permission == null || authorizationServiceProvider == null) {
            return false;
        }
        AuthorizationService authService = authorizationServiceProvider.getIfAvailable();
        return authService != null && authService.hasPermission(schoolId, actor.userId(), permission);
    }

    private void authorize(long schoolId) {
        authorize(schoolId, auth.requireCurrentUser());
    }

    private void authorize(long schoolId, AuthenticatedUser actor) {
        authorize(schoolId, actor, true, null);
    }

    private void authorize(long schoolId, AuthenticatedUser actor, boolean checkImportAvailability) {
        authorize(schoolId, actor, checkImportAvailability, null);
    }

    private void authorize(long schoolId, AuthenticatedUser actor, boolean checkImportAvailability, String dataset) {
        boolean operator = actor.role() == UserRole.SUPER_ADMIN;
        boolean schoolAdmin = actor.role() == UserRole.ADMIN && Long.valueOf(schoolId).equals(actor.schoolId());
        if (actor.impersonatorId() != null) {
            throw new ForbiddenException("You do not have access to this school's imports.");
        }
        if (!operator && !schoolAdmin) {
            if (dataset != null && hasDelegatedPermission(schoolId, actor, dataset)) {
                checkSchoolAndImportAvailability(schoolId, actor, checkImportAvailability);
                return;
            }
            if (dataset == null && hasAnyDelegatedPermission(schoolId, actor)) {
                checkSchoolAndImportAvailability(schoolId, actor, checkImportAvailability);
                return;
            }
            throw new ForbiddenException("You do not have access to this school's imports.");
        }
        checkSchoolAndImportAvailability(schoolId, actor, checkImportAvailability);
        Boolean activeActor = jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM user_role_mappings m
                    JOIN roles r ON r.id = m.role_id
                    JOIN users u ON u.id = m.user_id
                    WHERE m.user_id = ? AND m.is_active AND r.is_active AND upper(u.status) = 'ACTIVE'
                    AND r.archetype = ? AND (? OR m.school_id = ?)
                )
                """, Boolean.class, actor.userId(), operator ? "SUPER_ADMIN" : "SCHOOL_ADMIN", operator, schoolId);
        if (!Boolean.TRUE.equals(activeActor)) {
            throw new ForbiddenException("Your current role does not allow school imports.");
        }
    }

    private boolean hasAnyDelegatedPermission(long schoolId, AuthenticatedUser actor) {
        return hasDelegatedPermission(schoolId, actor, ADMISSION_ENQUIRIES)
                || hasDelegatedPermission(schoolId, actor, LIBRARY_BOOKS);
    }

    private void checkSchoolAndImportAvailability(long schoolId, AuthenticatedUser actor, boolean checkImportAvailability) {
        if (actor.impersonatorId() != null || (actor.role() != UserRole.SUPER_ADMIN
                && !Long.valueOf(schoolId).equals(actor.schoolId()))) {
            throw new ForbiddenException("You do not have access to this school's imports.");
        }
        if (checkImportAvailability && (!enabled || (!allowedSchools.isBlank()
                && java.util.Arrays.stream(allowedSchools.split(","))
                .map(String::strip).noneMatch(Long.toString(schoolId)::equals)))) {
            throw new ForbiddenException("Imports are disabled for this school.");
        }
        String status = jdbc.query("SELECT status FROM schools WHERE id = ?", (rs, n) -> rs.getString(1), schoolId)
                .stream().findFirst().orElseThrow(() -> new ResourceNotFoundException("School not found."));
        if (!"ACTIVE".equalsIgnoreCase(status)) {
            throw new ForbiddenException("Imports are available for activated schools.");
        }
    }

    private Stored requireJob(long schoolId, long jobId, boolean lock) {
        String sql = """
                SELECT job_id, category, status, academic_year_id, target_class_id, target_section_id, target_role_id,
                    preview_data, work_message,
                    staged_rows IS NOT NULL AS has_staging, %s AS staged_rows,
                    uploaded_by, confirmed_by, queued_role, source_digest, lease_token,
                    expires_at <= CURRENT_TIMESTAMP AS expired FROM data_import_jobs
                WHERE school_id = ? AND job_id = ? AND template_version IS NOT NULL
                """.formatted(lock ? "staged_rows" : "NULL::text") + (lock ? " FOR UPDATE" : "");
        return jdbc.query(sql, (rs, row) -> new Stored(mapJob(rs), rs.getString("staged_rows"),
                        rs.getBoolean("has_staging"), rs.getBoolean("expired"), rs.getObject("uploaded_by", Long.class),
                        rs.getObject("confirmed_by", Long.class), rs.getString("queued_role"),
                        rs.getString("source_digest"), rs.getObject("lease_token", UUID.class)), schoolId, jobId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Import job not found."));
    }

    private Job mapJob(java.sql.ResultSet rs) throws java.sql.SQLException {
        String status = rs.getString("status");
        if (rs.getBoolean("expired") && List.of("READY_TO_CONFIRM", "BLOCKED", "VALIDATION_QUEUED", "COMMIT_QUEUED").contains(status)) {
            status = "EXPIRED";
        }
        String preview = rs.getString("preview_data");
        return new Job(rs.getLong("job_id"), rs.getString("category"), status,
                preview == null ? null : decode(preview, new TypeReference<Preview>() {}),
                rs.getObject("academic_year_id", Long.class), rs.getString("work_message"),
                rs.getObject("target_class_id", Long.class), rs.getObject("target_section_id", Long.class),
                rs.getString("target_role_id"));
    }

    private <T> Page<T> page(List<T> records, int offset) {
        return new Page<>(records.subList(0, Math.min(50, records.size())), offset, records.size() > 50);
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to store import data", ex);
        }
    }

    private <T> T decode(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to read stored import data", ex);
        }
    }
}
