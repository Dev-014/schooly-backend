package com.school.erp.service.attendance;

import com.school.erp.dto.attendance.AttendanceRequest;
import com.school.erp.dto.attendance.AttendanceResponse;
import com.school.erp.dto.attendance.BulkAttendanceRequest;
import com.school.erp.entity.attendance.Attendance;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.student.Student;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.attendance.AttendanceRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.notification.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class AttendanceService {

    private final AttendanceRepository attendanceRepository;
    private final SchoolRepository schoolRepository;
    private final StudentRepository studentRepository;
    private final com.school.erp.repository.academic.SchoolClassRepository schoolClassRepository;
    private final com.school.erp.repository.student.StudentLeaveRepository studentLeaveRepository;
    private final com.school.erp.repository.hr.StaffRepository staffRepository;
    private final com.school.erp.repository.academic.ClassTeacherAssignmentRepository assignmentRepository;
    private final com.school.erp.repository.auth.UserAssignmentRepository userAssignmentRepository;
    private final AuthContextService authContextService;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Autowired(required = false)
    private com.school.erp.repository.student.StudentParentRepository studentParentRepository;

    @Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private com.school.erp.service.auth.AuthorizationService authorizationService;

    public AttendanceService(
            AttendanceRepository attendanceRepository,
            SchoolRepository schoolRepository,
            StudentRepository studentRepository,
            com.school.erp.repository.academic.SchoolClassRepository schoolClassRepository,
            com.school.erp.repository.student.StudentLeaveRepository studentLeaveRepository,
            com.school.erp.repository.hr.StaffRepository staffRepository,
            com.school.erp.repository.academic.ClassTeacherAssignmentRepository assignmentRepository,
            com.school.erp.repository.auth.UserAssignmentRepository userAssignmentRepository,
            AuthContextService authContextService
    ) {
        this.attendanceRepository = attendanceRepository;
        this.schoolRepository = schoolRepository;
        this.studentRepository = studentRepository;
        this.schoolClassRepository = schoolClassRepository;
        this.studentLeaveRepository = studentLeaveRepository;
        this.staffRepository = staffRepository;
        this.assignmentRepository = assignmentRepository;
        this.userAssignmentRepository = userAssignmentRepository;
        this.authContextService = authContextService;
    }

    public List<AttendanceResponse> getAttendance(Long schoolId, Long studentId) {
        return getAttendance(schoolId, studentId, null, null, null, null);
    }

    public List<AttendanceResponse> getAttendance(
            Long schoolId,
            Long studentId,
            Long classId,
            Long sectionId,
            java.time.LocalDate startDate,
            java.time.LocalDate endDate
    ) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        Long resolvedStudentId = studentId;
        if (resolvedStudentId != null) {
            if (!studentRepository.existsById(resolvedStudentId)) {
                List<Student> students = studentRepository.findByUserId(resolvedStudentId);
                if (!students.isEmpty()) {
                    resolvedStudentId = students.get(0).getId();
                }
            }
        }

        com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && currentUser.role() == com.school.erp.entity.auth.UserRole.STUDENT) {
            if (classId != null || sectionId != null) {
                throw new com.school.erp.exception.UnauthorizedException("You do not have access to class attendance");
            }
            List<Student> ownStudents = studentRepository.findByUserId(currentUser.userId()).stream()
                    .filter(student -> student.getSchool() != null && effectiveSchoolId.equals(student.getSchool().getId()))
                    .toList();
            if (ownStudents.isEmpty()) throw new ResourceNotFoundException("Student profile not found");
            if (studentId != null && !studentId.equals(currentUser.userId()) &&
                    ownStudents.stream().noneMatch(student -> student.getId().equals(studentId))) {
                throw new com.school.erp.exception.UnauthorizedException("You do not have access to this student's records");
            }
            resolvedStudentId = studentId == null || studentId.equals(currentUser.userId())
                    ? ownStudents.get(0).getId() : studentId;
        } else if (currentUser != null && currentUser.role() == com.school.erp.entity.auth.UserRole.PARENT) {
            if (studentParentRepository == null || classId != null || sectionId != null) {
                throw new com.school.erp.exception.UnauthorizedException("You do not have access to class attendance");
            }
            List<com.school.erp.entity.student.StudentParent> relations = studentParentRepository.findByIdParentUserId(currentUser.userId()).stream()
                    .filter(relation -> relation.getStudent() != null && relation.getStudent().getSchool() != null &&
                            effectiveSchoolId.equals(relation.getStudent().getSchool().getId()))
                    .toList();
            if (relations.isEmpty()) {
                throw new ResourceNotFoundException("No children linked to parent profile");
            }
            if (resolvedStudentId != null) {
                Long targetId = resolvedStudentId;
                boolean allowed = relations.stream().anyMatch(sp -> sp.getStudent() != null && sp.getStudent().getId().equals(targetId));
                if (!allowed) {
                    throw new com.school.erp.exception.UnauthorizedException("You do not have access to this student's records");
                }
            } else {
                resolvedStudentId = relations.get(0).getStudent().getId();
            }
        } else if (resolvedStudentId == null && classId == null) {
            if (currentUser != null && currentUser.userId() != null) {
                List<Student> students = studentRepository.findByUserId(currentUser.userId());
                if (!students.isEmpty()) {
                    resolvedStudentId = students.get(0).getId();
                }
            }
        }

        List<Attendance> records;
        if (classId != null) {
            List<Student> students = (sectionId != null)
                    ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(effectiveSchoolId, classId, sectionId)
                    : studentRepository.findBySchoolIdAndSchoolClassId(effectiveSchoolId, classId);
            List<Long> studentIds = students.stream().map(Student::getId).toList();
            if (studentIds.isEmpty()) return List.of();
            if (startDate != null && endDate != null) {
                records = attendanceRepository.findBySchoolIdAndAttendanceDateBetweenAndStudentIdIn(effectiveSchoolId, startDate, endDate, studentIds);
            } else if (startDate != null) {
                records = attendanceRepository.findBySchoolIdAndAttendanceDateAndStudentIdIn(effectiveSchoolId, startDate, studentIds);
            } else {
                records = attendanceRepository.findBySchoolIdAndAttendanceDateAndStudentIdIn(effectiveSchoolId, java.time.LocalDate.now(), studentIds);
            }
        } else if (resolvedStudentId != null) {
            if (startDate != null && endDate != null) {
                records = attendanceRepository.findBySchoolIdAndStudentIdAndAttendanceDateBetween(effectiveSchoolId, resolvedStudentId, startDate, endDate);
            } else {
                records = attendanceRepository.findBySchoolIdAndStudentId(effectiveSchoolId, resolvedStudentId);
            }
        } else {
            if (startDate != null && endDate != null) {
                records = attendanceRepository.findBySchoolIdAndAttendanceDateBetween(effectiveSchoolId, startDate, endDate);
            } else {
                records = attendanceRepository.findBySchoolId(effectiveSchoolId);
            }
        }
        return records.stream().map(this::toResponse).toList();
    }

    public com.school.erp.dto.attendance.AttendanceSummaryDTO getSummaryToday(Long schoolId) {
        return getSummaryToday(schoolId, null);
    }

    public com.school.erp.dto.attendance.AttendanceSummaryDTO getSummaryToday(Long schoolId, java.time.LocalDate targetDate) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        java.time.LocalDate date = targetDate != null ? targetDate : java.time.LocalDate.now();
        
        long totalStudents = studentRepository.countBySchoolId(effectiveSchoolId);
        long present = attendanceRepository.countBySchoolIdAndAttendanceDateAndStatus(effectiveSchoolId, date, "PRESENT");
        long absent = attendanceRepository.countBySchoolIdAndAttendanceDateAndStatus(effectiveSchoolId, date, "ABSENT");
        long late = attendanceRepository.countBySchoolIdAndAttendanceDateAndStatus(effectiveSchoolId, date, "LATE");
        long excused = attendanceRepository.countBySchoolIdAndAttendanceDateAndStatus(effectiveSchoolId, date, "EXCUSED");
        
        long pendingLeaves = studentLeaveRepository.countBySchoolIdAndStatus(effectiveSchoolId, "PENDING");

        long onCampus = present + late;
        int presentPercent = totalStudents == 0 ? 0 : (int) Math.round(((double) onCampus / totalStudents) * 100);
        
        return new com.school.erp.dto.attendance.AttendanceSummaryDTO((int) totalStudents, (int) present, (int) absent, (int) late, presentPercent, (int) pendingLeaves);
    }

    public List<com.school.erp.dto.attendance.analytics.AttendanceTrendDTO> getAttendanceTrends(Long schoolId, int days) {
        return getAttendanceTrends(schoolId, days, null);
    }

    public List<com.school.erp.dto.attendance.analytics.AttendanceTrendDTO> getAttendanceTrends(Long schoolId, int days, Long classId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        java.time.LocalDate startDate = java.time.LocalDate.now().minusDays(Math.max(1, days));
        List<Object[]> rawData = classId != null
                ? attendanceRepository.getAttendanceTrendsByDateAndClass(effectiveSchoolId, startDate, classId)
                : attendanceRepository.getAttendanceTrendsByDate(effectiveSchoolId, startDate);

        return rawData.stream().map(row -> new com.school.erp.dto.attendance.analytics.AttendanceTrendDTO(
                (java.time.LocalDate) row[0],
                ((Number) row[1]).intValue() * 100 / Math.max(1, ((Number) row[2]).intValue())
        )).toList();
    }

    public List<com.school.erp.dto.attendance.analytics.GradeAttendanceDTO> getGradeWiseAttendance(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<Object[]> rawData = attendanceRepository.getGradeWiseAttendance(effectiveSchoolId);
        java.util.Map<String, com.school.erp.dto.attendance.analytics.GradeAttendanceDTO> resultMap = new java.util.LinkedHashMap<>();

        for (Object[] row : rawData) {
            String className = (String) row[0];
            int total = ((Number) row[4]).intValue();
            double avgAttendance = total == 0 ? 0 : ((Number) row[2]).doubleValue() * 100.0 / total;
            double lateFreq = total == 0 ? 0 : ((Number) row[3]).doubleValue() * 100.0 / total;
            String performance = avgAttendance >= 90 ? "EXCELLENT" : (avgAttendance >= 80 ? "GOOD" : "NEEDS_IMPROVEMENT");
            resultMap.put(className, new com.school.erp.dto.attendance.analytics.GradeAttendanceDTO(
                    className,
                    ((Number) row[1]).intValue(),
                    Math.round(avgAttendance * 10.0) / 10.0,
                    Math.round(lateFreq * 10.0) / 10.0,
                    performance
            ));
        }

        // Ensure all registered classes for the school appear in analytics (1 grouped COUNT query instead of N)
        List<com.school.erp.entity.academic.SchoolClass> allClasses = schoolClassRepository.findBySchoolId(effectiveSchoolId);
        boolean hasMissingClass = allClasses.stream().anyMatch(sc -> !resultMap.containsKey(sc.getName()));
        if (hasMissingClass) {
            java.util.Map<Long, Long> countsByClassId = new java.util.HashMap<>();
            List<Object[]> countRows = studentRepository.countStudentsPerClass(effectiveSchoolId);
            if (countRows != null) {
                for (Object[] r : countRows) {
                    if (r != null && r.length >= 3 && r[0] != null && r[2] != null) {
                        countsByClassId.put(((Number) r[0]).longValue(), ((Number) r[2]).longValue());
                    }
                }
            }
            for (com.school.erp.entity.academic.SchoolClass sc : allClasses) {
                if (!resultMap.containsKey(sc.getName())) {
                    long classStudentCount = countsByClassId.getOrDefault(sc.getId(), 0L);
                    resultMap.put(sc.getName(), new com.school.erp.dto.attendance.analytics.GradeAttendanceDTO(
                            sc.getName(),
                            (int) classStudentCount,
                            0.0,
                            0.0,
                            "NEEDS_IMPROVEMENT"
                    ));
                }
            }
        }

        return new java.util.ArrayList<>(resultMap.values());
    }

    public List<AttendanceResponse> getAttendanceByDate(Long schoolId, Long classId, Long sectionId, java.time.LocalDate attendanceDate) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        
        List<Student> students = (sectionId != null) 
            ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(effectiveSchoolId, classId, sectionId)
            : studentRepository.findBySchoolIdAndSchoolClassId(effectiveSchoolId, classId);
            
        List<Long> studentIds = students.stream().map(Student::getId).toList();
        
        if (studentIds.isEmpty()) return List.of();
        
        List<Attendance> records = attendanceRepository.findBySchoolIdAndAttendanceDateAndStudentIdIn(effectiveSchoolId, attendanceDate, studentIds);
        return records.stream().map(this::toResponse).toList();
    }

    @Transactional
    public List<AttendanceResponse> saveBulkAttendance(BulkAttendanceRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        School school = getSchool(effectiveSchoolId);

        if (request.entries() == null || request.entries().isEmpty()) {
            return List.of();
        }

        List<Long> studentIds = request.entries().stream()
                .map(BulkAttendanceRequest.AttendanceEntry::studentId)
                .distinct()
                .toList();

        java.util.Map<Long, Student> studentsById = new java.util.HashMap<>();
        studentRepository.findByIdInAndSchoolId(studentIds, effectiveSchoolId)
                .forEach(s -> studentsById.put(s.getId(), s));

        java.util.Map<Long, Attendance> existingByStudentId = new java.util.HashMap<>();
        attendanceRepository.findBySchoolIdAndAttendanceDateAndStudentIdIn(
                effectiveSchoolId, request.attendanceDate(), studentIds)
                .forEach(a -> {
                    if (a.getStudent() != null && a.getStudent().getId() != null) {
                        existingByStudentId.put(a.getStudent().getId(), a);
                    }
                });

        java.util.Set<String> validatedClassSections = new java.util.HashSet<>();
        List<Attendance> toSave = new java.util.ArrayList<>(request.entries().size());

        for (BulkAttendanceRequest.AttendanceEntry entry : request.entries()) {
            Student student = studentsById.get(entry.studentId());
            if (student == null) {
                throw new com.school.erp.exception.ResourceNotFoundException("Student not found with id: " + entry.studentId());
            }
            Long classId = student.getSchoolClass() != null ? student.getSchoolClass().getId() : null;
            Long sectionId = student.getSectionId();
            String key = classId + ":" + sectionId;

            if (validatedClassSections.add(key)) {
                validateClassTeacherOrAdmin(effectiveSchoolId, student);
            }

            Attendance attendance = existingByStudentId.getOrDefault(student.getId(), new Attendance());
            attendance.setSchool(school);
            attendance.setStudent(student);
            attendance.setAttendanceDate(request.attendanceDate());
            attendance.setStatus(entry.status());
            toSave.add(attendance);
        }

        List<Attendance> savedList = attendanceRepository.saveAll(toSave);
        List<AttendanceResponse> responses = new java.util.ArrayList<>(savedList.size());
        for (Attendance saved : savedList) {
            responses.add(toResponse(saved));
        }
        for (Attendance saved : savedList) {
            try {
                dispatchAttendanceAlert(effectiveSchoolId, saved.getStudent(), saved);
            } catch (Exception ignored) {
            }
        }
        return responses;
    }

    @Transactional
    public AttendanceResponse createAttendance(AttendanceRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        School school = getSchool(effectiveSchoolId);
        Student student = getStudent(request.studentId(), effectiveSchoolId);
        validateClassTeacherOrAdmin(effectiveSchoolId, student);

        Attendance attendance = new Attendance();
        attendance.setSchool(school);
        attendance.setStudent(student);
        attendance.setAttendanceDate(request.attendanceDate());
        attendance.setStatus(request.status());

        Attendance saved = attendanceRepository.save(attendance);
        dispatchAttendanceAlert(effectiveSchoolId, student, saved);
        return toResponse(saved);
    }

    private void dispatchAttendanceAlert(Long schoolId, Student student, Attendance saved) {
        if (notificationService == null || saved == null || saved.getStatus() == null) {
            return;
        }
        String status = saved.getStatus().trim().toUpperCase();
        String studentName = formatStudentName(student);
        Map<String, Object> meta = new HashMap<>();
        meta.put("status", status);
        meta.put("date", saved.getAttendanceDate() != null ? saved.getAttendanceDate().toString() : "");
        meta.put("studentId", student.getId());

        if ("ABSENT".equals(status)) {
            notificationService.notifyStudentAndParents(
                    schoolId,
                    student,
                    NotificationType.ATTENDANCE_ABSENT,
                    NotificationPriority.HIGH,
                    "Attendance",
                    studentName + " marked absent on " + saved.getAttendanceDate() + ".",
                    "Attendance",
                    studentName + " marked absent on " + saved.getAttendanceDate() + ".",
                    "/attendance",
                    "ATTENDANCE",
                    saved.getId(),
                    meta
            );
        } else if ("PRESENT".equals(status)) {
            notificationService.notifyStudentAndParents(
                    schoolId,
                    student,
                    NotificationType.ATTENDANCE_PRESENT,
                    NotificationPriority.NORMAL,
                    "Attendance",
                    studentName + " marked present on " + saved.getAttendanceDate() + ".",
                    "Attendance",
                    studentName + " marked present on " + saved.getAttendanceDate() + ".",
                    "/attendance",
                    "ATTENDANCE",
                    saved.getId(),
                    meta
            );
        } else if ("LATE".equals(status)) {
            notificationService.notifyStudentAndParents(
                    schoolId,
                    student,
                    NotificationType.ATTENDANCE_LATE,
                    NotificationPriority.NORMAL,
                    "Attendance",
                    studentName + " marked late on " + saved.getAttendanceDate() + ".",
                    "Attendance",
                    studentName + " marked late on " + saved.getAttendanceDate() + ".",
                    "/attendance",
                    "ATTENDANCE",
                    saved.getId(),
                    meta
            );
        }
    }

    private String formatStudentName(Student student) {
        if (student == null) return "Student";
        if (student.getName() != null && !student.getName().isBlank()) return student.getName().trim();
        String full = ((student.getFirstName() != null ? student.getFirstName() : "") + " "
                + (student.getLastName() != null ? student.getLastName() : "")).trim();
        return full.isEmpty() ? "Student #" + student.getId() : full;
    }

    private void validateClassTeacherOrAdmin(Long schoolId, Student student) {
        com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser == null) {
            return;
        }
        // Super Admins, Admins, and Staff custom-role users (already checked by @PermissionRequired) can mark attendance
        if (currentUser.role() == com.school.erp.entity.auth.UserRole.SUPER_ADMIN ||
            currentUser.role() == com.school.erp.entity.auth.UserRole.ADMIN ||
            currentUser.role() == com.school.erp.entity.auth.UserRole.STAFF) {
            return;
        }

        // Users with a custom role or school-scoped attendance edit permission can mark attendance for any class
        if (authorizationService != null && currentUser.userId() != null) {
            boolean hasCustomOrSchoolScope = authorizationService.getEffectivePermissions(schoolId, currentUser.userId())
                    .stream()
                    .anyMatch(rp -> "attendance.attendance_record.edit".equals(rp.getPermission().getPermissionKey())
                            && ("school".equalsIgnoreCase(rp.getScopeType())
                                || (rp.getRole() != null && !rp.getRole().isSystemRole())));
            if (hasCustomOrSchoolScope) {
                return;
            }
        }

        // For non-admin (e.g. TEACHER, STAFF, or custom roles), verify assignment
        if (currentUser.userId() != null) {
            Long classId = student.getSchoolClass() != null ? student.getSchoolClass().getId() : null;
            Long sectionId = student.getSectionId();

            if (classId != null) {
                // Check 1: class_teacher_assignments table
                boolean isAssignedInTable = false;
                java.util.Optional<com.school.erp.entity.hr.Staff> staffOpt = staffRepository.findByUserId(currentUser.userId());
                if (staffOpt.isPresent()) {
                    Long staffId = staffOpt.get().getId();
                    if (sectionId != null) {
                        isAssignedInTable = assignmentRepository.existsBySchoolIdAndStaffIdAndSchoolClassIdAndSectionIdAndStatus(
                                schoolId, staffId, classId, sectionId, "ACTIVE")
                                || assignmentRepository.existsBySchoolIdAndStaffIdAndSchoolClassIdAndSectionIsNullAndStatus(
                                schoolId, staffId, classId, "ACTIVE");
                    } else {
                        isAssignedInTable = assignmentRepository.existsBySchoolIdAndStaffIdAndSchoolClassIdAndStatus(
                                schoolId, staffId, classId, "ACTIVE");
                    }
                }

                // Check 2: user_assignments table (HR / Staff assignments)
                boolean isAssignedInUserAssignments;
                if (sectionId != null) {
                    isAssignedInUserAssignments = userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSectionIdAndIsActiveTrue(
                            schoolId, currentUser.userId(), "class_teacher", classId, sectionId) ||
                            userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndSectionIdIsNullAndIsActiveTrue(
                                    schoolId, currentUser.userId(), "class_teacher", classId);
                } else {
                    isAssignedInUserAssignments = userAssignmentRepository.existsBySchoolIdAndUserIdAndAssignmentTypeAndClassIdAndIsActiveTrue(
                            schoolId, currentUser.userId(), "class_teacher", classId);
                }

                if (isAssignedInTable || isAssignedInUserAssignments) {
                    return;
                }

                String sectionMsg = sectionId != null ? "Section " + sectionId : "the assigned section";
                String classMsg = student.getSchoolClass() != null && student.getSchoolClass().getName() != null
                        ? student.getSchoolClass().getName() : "Class " + classId;
                throw new com.school.erp.exception.ForbiddenException(
                        "Access Denied: You are not assigned to mark attendance for " + classMsg + " (" + sectionMsg + ")."
                );
            }
        }
    }


    private School getSchool(Long schoolId) {
        return schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found for id " + schoolId));
    }

    private Student getStudent(Long studentId, Long schoolId) {
        return studentRepository.findByIdAndSchoolId(studentId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Student not found for id " + studentId + " and schoolId " + schoolId
                ));
    }

    private AttendanceResponse toResponse(Attendance attendance) {
        return new AttendanceResponse(
                attendance.getId(),
                attendance.getStudent().getId(),
                attendance.getSchool().getId(),
                attendance.getAttendanceDate(),
                attendance.getStatus()
        );
    }
}
