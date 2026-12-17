package com.school.erp.service.attendance;

import com.school.erp.dto.attendance.BulkSubjectAttendanceRequest;
import com.school.erp.dto.attendance.StudentSubjectAttendanceSummaryDTO;
import com.school.erp.dto.attendance.SubjectAttendanceRequest;
import com.school.erp.dto.attendance.SubjectAttendanceResponse;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.academic.Subject;
import com.school.erp.entity.academic.TimetableEntry;
import com.school.erp.entity.attendance.SubjectAttendance;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.academic.ClassTeacherAssignmentRepository;
import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.academic.SubjectRepository;
import com.school.erp.repository.academic.TimetableEntryRepository;
import com.school.erp.repository.attendance.SubjectAttendanceRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.notification.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class SubjectAttendanceService {

    private final SubjectAttendanceRepository subjectAttendanceRepository;
    private final SchoolRepository schoolRepository;
    private final StudentRepository studentRepository;
    private final SchoolClassRepository classRepository;

    @Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private com.school.erp.service.auth.AuthorizationService authorizationService;
    private final SectionRepository sectionRepository;
    private final SubjectRepository subjectRepository;
    private final TimetableEntryRepository timetableEntryRepository;
    private final ClassTeacherAssignmentRepository classTeacherAssignmentRepository;
    private final com.school.erp.repository.auth.UserAssignmentRepository userAssignmentRepository;
    private final StaffRepository staffRepository;
    private final AuthContextService authContextService;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Autowired(required = false)
    private com.school.erp.repository.student.StudentParentRepository studentParentRepository;

    public SubjectAttendanceService(
            SubjectAttendanceRepository subjectAttendanceRepository,
            SchoolRepository schoolRepository,
            StudentRepository studentRepository,
            SchoolClassRepository classRepository,
            SectionRepository sectionRepository,
            SubjectRepository subjectRepository,
            TimetableEntryRepository timetableEntryRepository,
            ClassTeacherAssignmentRepository classTeacherAssignmentRepository,
            com.school.erp.repository.auth.UserAssignmentRepository userAssignmentRepository,
            StaffRepository staffRepository,
            AuthContextService authContextService
    ) {
        this.subjectAttendanceRepository = subjectAttendanceRepository;
        this.schoolRepository = schoolRepository;
        this.studentRepository = studentRepository;
        this.classRepository = classRepository;
        this.sectionRepository = sectionRepository;
        this.subjectRepository = subjectRepository;
        this.timetableEntryRepository = timetableEntryRepository;
        this.classTeacherAssignmentRepository = classTeacherAssignmentRepository;
        this.userAssignmentRepository = userAssignmentRepository;
        this.staffRepository = staffRepository;
        this.authContextService = authContextService;
    }

    private Long resolvePersonalStudent(Long schoolId, Long requestedId, AuthenticatedUser user) {
        if (user == null || (user.role() != UserRole.STUDENT && user.role() != UserRole.PARENT)) return requestedId;

        List<Student> accessible;
        if (user.role() == UserRole.STUDENT) {
            accessible = studentRepository.findByUserId(user.userId());
        } else {
            if (studentParentRepository == null) throw new ForbiddenException("Student access is unavailable");
            accessible = studentParentRepository.findByIdParentUserId(user.userId()).stream()
                    .map(relation -> relation.getStudent())
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }
        List<Student> schoolStudents = accessible.stream()
                .filter(student -> student.getSchool() != null && schoolId.equals(student.getSchool().getId()))
                .toList();
        if (schoolStudents.isEmpty()) throw new ResourceNotFoundException("Student profile not found");
        if (requestedId == null || (user.role() == UserRole.STUDENT && requestedId.equals(user.userId()))) {
            return schoolStudents.get(0).getId();
        }
        return schoolStudents.stream().map(Student::getId).filter(requestedId::equals).findFirst()
                .orElseThrow(() -> new ForbiddenException("You do not have access to this student's records"));
    }

    public List<SubjectAttendanceResponse> getSubjectAttendanceByPeriod(
            Long schoolId, Long classId, Long sectionId, Long subjectId, LocalDate attendanceDate
    ) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && (currentUser.role() == UserRole.STUDENT || currentUser.role() == UserRole.PARENT)) {
            throw new ForbiddenException("You do not have access to class attendance");
        }
        List<SubjectAttendance> records = (sectionId != null)
                ? subjectAttendanceRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndSubjectIdAndAttendanceDate(
                effectiveSchoolId, classId, sectionId, subjectId, attendanceDate)
                : subjectAttendanceRepository.findBySchoolIdAndSchoolClassIdAndSubjectIdAndAttendanceDate(
                effectiveSchoolId, classId, subjectId, attendanceDate);


        return records.stream().map(this::toResponse).toList();
    }

    public List<SubjectAttendanceResponse> getSubjectAttendanceByRange(
            Long schoolId, Long classId, Long sectionId, Long subjectId, LocalDate startDate, LocalDate endDate, Long studentId
    ) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && (currentUser.role() == UserRole.STUDENT || currentUser.role() == UserRole.PARENT)) {
            if (classId != null || sectionId != null) throw new ForbiddenException("You do not have access to class attendance");
            studentId = resolvePersonalStudent(effectiveSchoolId, studentId, currentUser);
        }
        List<SubjectAttendance> records;

        if (studentId != null) {
            if (subjectId != null) {
                records = subjectAttendanceRepository.findBySchoolIdAndStudentIdAndSubjectIdAndAttendanceDateBetween(
                        effectiveSchoolId, studentId, subjectId, startDate, endDate);
            } else {
                records = subjectAttendanceRepository.findBySchoolIdAndStudentIdAndAttendanceDateBetween(
                        effectiveSchoolId, studentId, startDate, endDate);
            }
        } else if (classId != null) {
            if (subjectId != null) {
                records = (sectionId != null)
                        ? subjectAttendanceRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndSubjectIdAndAttendanceDateBetween(
                        effectiveSchoolId, classId, sectionId, subjectId, startDate, endDate)
                        : subjectAttendanceRepository.findBySchoolIdAndSchoolClassIdAndSubjectIdAndAttendanceDateBetween(
                        effectiveSchoolId, classId, subjectId, startDate, endDate);
            } else {
                records = (sectionId != null)
                        ? subjectAttendanceRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndAttendanceDateBetween(
                        effectiveSchoolId, classId, sectionId, startDate, endDate)
                        : subjectAttendanceRepository.findBySchoolIdAndSchoolClassIdAndAttendanceDateBetween(
                        effectiveSchoolId, classId, startDate, endDate);
            }
        } else {
            Long resolvedStudentId = null;
            if (currentUser != null && currentUser.userId() != null) {
                List<Student> students = studentRepository.findByUserId(currentUser.userId());
                if (!students.isEmpty()) {
                    resolvedStudentId = students.get(0).getId();
                }
            }
            if (resolvedStudentId != null) {
                records = (subjectId != null)
                        ? subjectAttendanceRepository.findBySchoolIdAndStudentIdAndSubjectIdAndAttendanceDateBetween(
                        effectiveSchoolId, resolvedStudentId, subjectId, startDate, endDate)
                        : subjectAttendanceRepository.findBySchoolIdAndStudentIdAndAttendanceDateBetween(
                        effectiveSchoolId, resolvedStudentId, startDate, endDate);
            } else {
                records = List.of();
            }
        }

        return records.stream().map(this::toResponse).toList();
    }

    public List<SubjectAttendanceResponse> getStudentSubjectAttendance(Long schoolId, Long studentId) {
        return getStudentSubjectAttendance(schoolId, studentId, null);
    }

    public List<SubjectAttendanceResponse> getStudentSubjectAttendance(Long schoolId, Long studentId, Long subjectId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        Long resolvedStudentId = resolvePersonalStudent(effectiveSchoolId, studentId, currentUser);

        if (resolvedStudentId == null) {
            if (currentUser != null && currentUser.userId() != null) {
                List<Student> students = studentRepository.findByUserId(currentUser.userId());
                if (!students.isEmpty()) {
                    resolvedStudentId = students.get(0).getId();
                }
            }
        }

        if (resolvedStudentId == null) {
            return List.of();
        }

        List<SubjectAttendance> records = (subjectId != null)
                ? subjectAttendanceRepository.findBySchoolIdAndStudentIdAndSubjectId(effectiveSchoolId, resolvedStudentId, subjectId)
                : subjectAttendanceRepository.findBySchoolIdAndStudentId(effectiveSchoolId, resolvedStudentId);

        return records
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<StudentSubjectAttendanceSummaryDTO> getStudentSubjectSummary(Long schoolId, Long studentId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        Long resolvedStudentId = resolvePersonalStudent(effectiveSchoolId, studentId, currentUser);

        if (resolvedStudentId == null) {
            if (currentUser != null && currentUser.userId() != null) {
                List<Student> students = studentRepository.findByUserId(currentUser.userId());
                if (!students.isEmpty()) {
                    resolvedStudentId = students.get(0).getId();
                }
            }
        }

        if (resolvedStudentId == null) {
            return List.of();
        }

        List<Object[]> rawList = subjectAttendanceRepository.getSubjectWiseAttendanceSummary(effectiveSchoolId, resolvedStudentId);
        return rawList.stream().map(row -> {
            Long subId = ((Number) row[0]).longValue();
            String subName = (String) row[1];
            String subCode = (String) row[2];
            long total = ((Number) row[3]).longValue();
            long attended = ((Number) row[4]).longValue();
            int percentage = total == 0 ? 0 : (int) Math.round(((double) attended / total) * 100);
            return new StudentSubjectAttendanceSummaryDTO(subId, subName, subCode, total, attended, percentage);
        }).toList();
    }

    @Transactional
    public List<SubjectAttendanceResponse> saveBulkSubjectAttendance(BulkSubjectAttendanceRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        School school = schoolRepository.findById(effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));

        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));

        Section section = (request.sectionId() != null)
                ? sectionRepository.findByIdAndSchoolId(request.sectionId(), effectiveSchoolId).orElse(null)
                : null;

        Subject subject = subjectRepository.findByIdAndSchoolId(request.subjectId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject not found"));

        TimetableEntry timetableEntry = (request.timetableEntryId() != null)
                ? timetableEntryRepository.findById(request.timetableEntryId()).orElse(null)
                : null;

        validateSubjectTeacherOrAdmin(effectiveSchoolId, request.classId(), request.sectionId(), request.subjectId());

        Long markedBy = resolveCurrentStaffOrUserId();

        List<Long> entryStudentIds = request.entries().stream()
                .map(BulkSubjectAttendanceRequest.SubjectAttendanceEntry::studentId)
                .toList();
        java.util.Map<Long, Student> studentsById = new java.util.HashMap<>();
        if (!entryStudentIds.isEmpty()) {
            studentRepository.findByIdInAndSchoolId(entryStudentIds, effectiveSchoolId)
                    .forEach(s -> studentsById.put(s.getId(), s));
        }

        java.util.Map<Long, SubjectAttendance> existingByStudentId = new java.util.HashMap<>();
        if (request.timetableEntryId() != null && !entryStudentIds.isEmpty()) {
            subjectAttendanceRepository.findBySchoolIdAndStudentIdInAndSubjectIdAndAttendanceDateAndTimetableEntryId(
                    effectiveSchoolId, entryStudentIds, subject.getId(), request.attendanceDate(), request.timetableEntryId())
                    .forEach(sa -> {
                        if (sa.getStudent() != null && sa.getStudent().getId() != null) {
                            existingByStudentId.put(sa.getStudent().getId(), sa);
                        }
                    });
        }

        List<SubjectAttendance> toSave = new ArrayList<>(request.entries().size());
        for (BulkSubjectAttendanceRequest.SubjectAttendanceEntry entry : request.entries()) {
            Student student = studentsById.get(entry.studentId());
            if (student == null) {
                throw new ResourceNotFoundException("Student not found for id: " + entry.studentId());
            }

            if (student.getSchoolClass() != null && !student.getSchoolClass().getId().equals(request.classId())) {
                throw new BadRequestException("Student with id " + entry.studentId() + " does not belong to class " + request.classId());
            }
            if (request.sectionId() != null && student.getSectionId() != null && !student.getSectionId().equals(request.sectionId())) {
                throw new BadRequestException("Student with id " + entry.studentId() + " does not belong to section " + request.sectionId());
            }

            SubjectAttendance attendance = existingByStudentId.getOrDefault(student.getId(), new SubjectAttendance());

            attendance.setSchool(school);
            attendance.setStudent(student);
            attendance.setSchoolClass(schoolClass);
            attendance.setSection(section);
            attendance.setSubject(subject);
            attendance.setTimetableEntry(timetableEntry);
            attendance.setAttendanceDate(request.attendanceDate());
            attendance.setStatus(entry.status());
            attendance.setRemarks(entry.remarks());
            attendance.setMarkedBy(markedBy);
            toSave.add(attendance);
        }

        List<SubjectAttendance> savedList = subjectAttendanceRepository.saveAll(toSave);
        List<SubjectAttendanceResponse> responses = new ArrayList<>(savedList.size());
        for (SubjectAttendance saved : savedList) {
            responses.add(toResponse(saved));
        }
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            for (SubjectAttendance saved : savedList) {
                try {
                    dispatchSubjectAttendanceAlert(effectiveSchoolId, saved.getStudent(), subject, saved);
                } catch (Exception ignored) {
                }
            }
        });

        return responses;
    }

    @Transactional
    public SubjectAttendanceResponse createSubjectAttendance(SubjectAttendanceRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        validateSubjectTeacherOrAdmin(effectiveSchoolId, request.classId(), request.sectionId(), request.subjectId());

        School school = schoolRepository.findById(effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));
        Student student = studentRepository.findByIdAndSchoolId(request.studentId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        Section section = (request.sectionId() != null)
                ? sectionRepository.findByIdAndSchoolId(request.sectionId(), effectiveSchoolId).orElse(null)
                : null;
        Subject subject = subjectRepository.findByIdAndSchoolId(request.subjectId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject not found"));
        TimetableEntry timetableEntry = (request.timetableEntryId() != null)
                ? timetableEntryRepository.findById(request.timetableEntryId()).orElse(null)
                : null;

        SubjectAttendance attendance = new SubjectAttendance();
        attendance.setSchool(school);
        attendance.setStudent(student);
        attendance.setSchoolClass(schoolClass);
        attendance.setSection(section);
        attendance.setSubject(subject);
        attendance.setTimetableEntry(timetableEntry);
        attendance.setAttendanceDate(request.attendanceDate());
        attendance.setStatus(request.status());
        attendance.setRemarks(request.remarks());
        attendance.setMarkedBy(resolveCurrentStaffOrUserId());

        SubjectAttendance saved = subjectAttendanceRepository.save(attendance);
        dispatchSubjectAttendanceAlert(effectiveSchoolId, student, subject, saved);
        return toResponse(saved);
    }

    private void dispatchSubjectAttendanceAlert(Long schoolId, Student student, Subject subject, SubjectAttendance saved) {
        if (notificationService == null || saved == null || saved.getStatus() == null) {
            return;
        }
        String status = saved.getStatus().trim().toUpperCase();
        if (!"ABSENT".equals(status) && !"LATE".equals(status)) {
            return;
        }
        String studentName = student.getName() != null
                ? student.getName()
                : ((student.getFirstName() != null ? student.getFirstName() : "") + " " +
                   (student.getLastName() != null ? student.getLastName() : "")).trim();
        String subjectName = subject != null ? subject.getName() : "Subject";
        Map<String, Object> meta = new HashMap<>();
        meta.put("status", status);
        meta.put("subject", subjectName);
        meta.put("date", saved.getAttendanceDate() != null ? saved.getAttendanceDate().toString() : "");

        NotificationType type = "ABSENT".equals(status)
                ? NotificationType.ATTENDANCE_ABSENT
                : NotificationType.ATTENDANCE_LATE;
        NotificationPriority priority = "ABSENT".equals(status)
                ? NotificationPriority.HIGH
                : NotificationPriority.NORMAL;

        notificationService.notifyStudentAndParents(
                schoolId,
                student,
                type,
                priority,
                "Attendance (" + subjectName + "): " + status,
                "Marked " + status.toLowerCase() + " for " + subjectName + " on " + saved.getAttendanceDate() + ".",
                "Attendance (" + subjectName + "): " + studentName,
                studentName + " marked " + status.toLowerCase() + " for " + subjectName + " on " + saved.getAttendanceDate() + ".",
                "/attendance",
                "SUBJECT_ATTENDANCE",
                saved.getId(),
                meta
        );
    }

    private void validateSubjectTeacherOrAdmin(Long schoolId, Long classId, Long sectionId, Long subjectId) {
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser == null) {
            return;
        }
        if (currentUser.role() == UserRole.SUPER_ADMIN
                || currentUser.role() == UserRole.ADMIN
                || currentUser.role() == UserRole.STAFF) {
            return;
        }

        // Users with a custom role or school-scoped subject attendance edit permission can mark attendance
        if (authorizationService != null && currentUser.userId() != null) {
            boolean hasCustomOrSchoolScope = authorizationService.getEffectivePermissions(schoolId, currentUser.userId())
                    .stream()
                    .anyMatch(rp -> "attendance.subject_attendance.edit".equals(rp.getPermission().getPermissionKey())
                            && ("school".equalsIgnoreCase(rp.getScopeType())
                                || (rp.getRole() != null && !rp.getRole().isSystemRole())));
            if (hasCustomOrSchoolScope) {
                return;
            }
        }

        if (currentUser.userId() != null) {
            Long staffId = staffRepository.findByUserId(currentUser.userId()).map(Staff::getId).orElse(null);

            // 1. Check if assigned as Subject Teacher in Timetable
            if (staffId != null) {
                boolean isSubjectTeacher;
                if (sectionId != null) {
                    isSubjectTeacher = timetableEntryRepository.existsBySchoolIdAndTeacherIdAndSchoolClassIdAndSectionIdAndSubjectId(
                            schoolId, staffId, classId, sectionId, subjectId)
                            || timetableEntryRepository.existsBySchoolIdAndTeacherIdAndSchoolClassIdAndSectionIsNullAndSubjectId(
                            schoolId, staffId, classId, subjectId);
                } else {
                    isSubjectTeacher = timetableEntryRepository.existsBySchoolIdAndTeacherIdAndSchoolClassIdAndSubjectId(
                            schoolId, staffId, classId, subjectId);
                }

                if (isSubjectTeacher) {
                    return;
                }

                // 2. Check if assigned as Class Teacher in class_teacher_assignments table
                boolean isClassTeacher;
                if (sectionId != null) {
                    isClassTeacher = classTeacherAssignmentRepository.existsBySchoolIdAndStaffIdAndSchoolClassIdAndSectionIdAndStatus(
                            schoolId, staffId, classId, sectionId, "ACTIVE")
                            || classTeacherAssignmentRepository.existsBySchoolIdAndStaffIdAndSchoolClassIdAndSectionIsNullAndStatus(
                            schoolId, staffId, classId, "ACTIVE");
                } else {
                    isClassTeacher = classTeacherAssignmentRepository.existsBySchoolIdAndStaffIdAndSchoolClassIdAndStatus(
                            schoolId, staffId, classId, "ACTIVE");
                }

                if (isClassTeacher) {
                    return;
                }
            }

            // 3. Check user_assignments table (HR / Staff assignments)
            boolean isAssignedInUserAssignments;
            if (sectionId != null) {
                isAssignedInUserAssignments =
                        userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSectionIdAndSubjectIdAndIsActiveTrue(
                                schoolId, currentUser.userId(), "subject_teacher", classId, sectionId, subjectId) ||
                        userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSubjectIdAndSectionIdIsNullAndIsActiveTrue(
                                schoolId, currentUser.userId(), "subject_teacher", classId, subjectId) ||
                        userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSectionIdAndIsActiveTrue(
                                schoolId, currentUser.userId(), "class_teacher", classId, sectionId) ||
                        userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSectionIdIsNullAndIsActiveTrue(
                                schoolId, currentUser.userId(), "class_teacher", classId);
            } else {
                isAssignedInUserAssignments =
                        userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSubjectIdAndIsActiveTrue(
                                schoolId, currentUser.userId(), "subject_teacher", classId, subjectId) ||
                        userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndIsActiveTrue(
                                schoolId, currentUser.userId(), "class_teacher", classId);
            }

            if (isAssignedInUserAssignments) {
                return;
            }

            throw new ForbiddenException("Access Denied: Only the assigned Subject Teacher, Class Teacher, or School Administrator can mark attendance for this subject.");
        }
    }

    private Long resolveCurrentStaffOrUserId() {
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser == null) {
            return null;
        }
        if (currentUser.userId() != null) {
            return staffRepository.findByUserId(currentUser.userId())
                    .map(Staff::getId)
                    .orElse(currentUser.userId());
        }
        return null;
    }

    private SubjectAttendanceResponse toResponse(SubjectAttendance sa) {
        String studentName = sa.getStudent().getName() != null
                ? sa.getStudent().getName()
                : ((sa.getStudent().getFirstName() != null ? sa.getStudent().getFirstName() : "") + " " +
                   (sa.getStudent().getLastName() != null ? sa.getStudent().getLastName() : "")).trim();

        return new SubjectAttendanceResponse(
                sa.getId(),
                sa.getSchool().getId(),
                sa.getStudent().getId(),
                studentName,
                sa.getSchoolClass().getId(),
                sa.getSchoolClass().getName(),
                sa.getSection() != null ? sa.getSection().getId() : null,
                sa.getSection() != null ? sa.getSection().getName() : null,
                sa.getSubject().getId(),
                sa.getSubject().getName(),
                sa.getSubject().getCode(),
                sa.getTimetableEntry() != null ? sa.getTimetableEntry().getId() : null,
                sa.getAttendanceDate(),
                sa.getStatus(),
                sa.getRemarks()
        );
    }

}
