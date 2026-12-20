package com.school.erp.service.student;

import com.school.erp.dto.academic.ClassTeacherAssignmentResponse;
import com.school.erp.dto.academic.ClassSubjectAssignmentResponse;
import com.school.erp.dto.student.StudentLeaveRequest;
import com.school.erp.dto.student.StudentLeaveResponse;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentLeave;
import com.school.erp.enums.file.FileCategory;
import com.school.erp.enums.file.FileEntityType;
import com.school.erp.enums.file.FileStatus;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.student.StudentLeaveRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.academic.AcademicService;
import com.school.erp.service.notification.NotificationService;
import com.school.erp.service.file.FileManagementService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class StudentLeaveService {

    private final StudentLeaveRepository leaveRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final AuthContextService authContextService;
    private final AcademicService academicService;
    private final StudentParentRepository studentParentRepository;
    private final AuthorizationService authorizationService;
    private final FileManagementService fileManagementService;

    @Autowired(required = false)
    private NotificationService notificationService;

    public StudentLeaveService(
            StudentLeaveRepository leaveRepository,
            StudentRepository studentRepository,
            SchoolRepository schoolRepository,
            AuthContextService authContextService,
            AcademicService academicService,
            StudentParentRepository studentParentRepository,
            AuthorizationService authorizationService,
            FileManagementService fileManagementService
    ) {
        this.leaveRepository = leaveRepository;
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.authContextService = authContextService;
        this.academicService = academicService;
        this.studentParentRepository = studentParentRepository;
        this.authorizationService = authorizationService;
        this.fileManagementService = fileManagementService;
    }

    public List<StudentLeaveResponse> getAllLeaves(Long schoolId, Long studentId) {
        return getAllLeaves(schoolId, studentId, null, null, null, null);
    }

    public List<StudentLeaveResponse> getAllLeaves(Long schoolId, Long studentId, Long classId, Long sectionId, LocalDate startDate, LocalDate endDate) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        if ((startDate == null) != (endDate == null) || (startDate != null && startDate.isAfter(endDate)) ||
                (sectionId != null && classId == null) || (studentId != null && classId != null) || (classId != null && (startDate == null || endDate == null)) ||
                (startDate != null && studentId == null && classId == null)) {
            throw new com.school.erp.exception.BadRequestException("Choose a student or class and a valid date range");
        }
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && (currentUser.role() == UserRole.STUDENT || currentUser.role() == UserRole.PARENT)) {
            if (classId != null || sectionId != null) throw new ForbiddenException("You do not have access to class leave records");
            List<Student> accessible = currentUser.role() == UserRole.STUDENT
                    ? studentRepository.findByUserId(currentUser.userId())
                    : studentParentRepository.findByIdParentUserId(currentUser.userId()).stream()
                        .map(relation -> relation.getStudent()).filter(java.util.Objects::nonNull).toList();
            List<Long> accessibleIds = accessible.stream().filter(s -> s.getSchool() != null && effectiveSchoolId.equals(s.getSchool().getId())).map(Student::getId).toList();
            if (currentUser.role() == UserRole.STUDENT && studentId != null && studentId.equals(currentUser.userId()) && !accessibleIds.isEmpty()) {
                studentId = accessibleIds.get(0);
            }
            if (studentId == null) {
                return accessibleIds.stream().flatMap(id -> leaveRepository.findBySchoolIdAndStudentId(effectiveSchoolId, id).stream())
                        .filter(leave -> (startDate == null || !leave.getToDate().isBefore(startDate)) && (endDate == null || !leave.getFromDate().isAfter(endDate)))
                        .map(this::toResponse).toList();
            }
            if (!accessibleIds.contains(studentId)) throw new ForbiddenException("Choose an accessible student");
        }
        List<StudentLeave> leaves;
        if (studentId != null && startDate != null && endDate != null) {
            leaves = leaveRepository.findBySchoolIdAndStudentIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(effectiveSchoolId, studentId, endDate, startDate);
        } else if (classId != null && sectionId != null && startDate != null && endDate != null) {
            leaves = leaveRepository.findBySchoolIdAndStudentSchoolClassIdAndStudentSectionIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(effectiveSchoolId, classId, sectionId, endDate, startDate);
        } else if (classId != null && startDate != null && endDate != null) {
            leaves = leaveRepository.findBySchoolIdAndStudentSchoolClassIdAndFromDateLessThanEqualAndToDateGreaterThanEqual(effectiveSchoolId, classId, endDate, startDate);
        } else if (studentId != null) {
            leaves = leaveRepository.findBySchoolIdAndStudentId(effectiveSchoolId, studentId);
        } else {
            leaves = leaveRepository.findBySchoolId(effectiveSchoolId);
        }

        if (currentUser != null && currentUser.role() == UserRole.TEACHER) {
            List<ClassTeacherAssignmentResponse> classAssignments =
                    academicService.getMyClassTeacherAssignments(effectiveSchoolId);
            leaves = leaves.stream()
                    .filter(leave -> {
                        if (leave.getStudent() == null || leave.getStudent().getSchoolClass() == null) {
                            return false;
                        }
                        Long leaveClassId = leave.getStudent().getSchoolClass().getId();
                        Long leaveSectionId = leave.getStudent().getSectionId();
                        return classAssignments.stream().anyMatch(a ->
                                a.classId().equals(leaveClassId) && (a.sectionId() == null || a.sectionId().equals(leaveSectionId))
                        );
                    })
                    .toList();
        }

        return leaves.stream()
                .map(this::toResponse)
                .toList();
    }

    public List<StudentLeaveResponse> getAllLeaves(Long schoolId) {
        return getAllLeaves(schoolId, null);
    }

    @Transactional
    public StudentLeaveResponse createLeave(StudentLeaveRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        School school = schoolRepository.findById(effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found"));

        Student student = studentRepository.findById(request.studentId())
                .orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        
        if (!student.getSchool().getId().equals(effectiveSchoolId)) {
            throw new IllegalArgumentException("Student does not belong to this school");
        }

        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && currentUser.role() == UserRole.TEACHER) {
            List<ClassTeacherAssignmentResponse> classAssignments =
                    academicService.getMyClassTeacherAssignments(effectiveSchoolId);
            List<ClassSubjectAssignmentResponse> subjectAssignments =
                    academicService.getMySubjectTeacherAssignments(effectiveSchoolId);
            Long classId = student.getSchoolClass() != null ? student.getSchoolClass().getId() : null;
            Long sectionId = student.getSectionId();

            boolean isAssigned = classId != null && (
                    classAssignments.stream().anyMatch(a ->
                            a.classId().equals(classId) && (a.sectionId() == null || a.sectionId().equals(sectionId))
                    ) || subjectAssignments.stream().anyMatch(a ->
                            a.classId().equals(classId) && (a.sectionId() == null || a.sectionId().equals(sectionId))
                    )
            );
            if (!isAssigned) {
                throw new ForbiddenException("Teachers can only apply leaves for students in their assigned class and section");
            }
        }

        StudentLeave leave = new StudentLeave();
        leave.setSchool(school);
        leave.setStudent(student);
        leave.setApplyDate(LocalDate.now());
        leave.setFromDate(request.fromDate());
        leave.setToDate(request.toDate());
        leave.setDays(request.days());
        leave.setReason(request.reason());
        
        if (request.status() != null && !request.status().isBlank()) {
            leave.setStatus(request.status());
        }
        if (request.attachmentFileId() != null) {
            leave.setAttachmentFileId(request.attachmentFileId());
        }
        if (request.attachmentFileName() != null) {
            leave.setAttachmentFileName(request.attachmentFileName());
        }
        if (request.attachmentUrl() != null) {
            leave.setAttachmentUrl(request.attachmentUrl());
        }
        
        StudentLeave saved = leaveRepository.save(leave);

        if (notificationService != null) {
            String title = "Student Leave";
            String message = student.getName() + " applied for leave (" + saved.getFromDate() + " to " + saved.getToDate() + ").";
            Map<String, Object> metadata = Map.of(
                    "leaveId", saved.getId(),
                    "studentId", student.getId(),
                    "studentName", student.getName(),
                    "fromDate", saved.getFromDate().toString(),
                    "toDate", saved.getToDate().toString()
            );

            notificationService.notifyClassTeachersOfStudent(
                    effectiveSchoolId,
                    student,
                    NotificationType.STUDENT_LEAVE_REQUESTED,
                    NotificationPriority.HIGH,
                    title,
                    message,
                    "/app/leave?tab=student",
                    "Review Leave",
                    "STUDENT_LEAVE",
                    String.valueOf(saved.getId()),
                    metadata
            );

            notificationService.notifySchoolAdmins(
                    effectiveSchoolId,
                    NotificationType.STUDENT_LEAVE_REQUESTED,
                    NotificationPriority.MEDIUM,
                    title,
                    message,
                    "/app/leave?tab=student",
                    "Review Leave",
                    "STUDENT_LEAVE",
                    String.valueOf(saved.getId()),
                    metadata
            );
        }

        return toResponse(saved);
    }

    @Transactional
    public StudentLeaveResponse updateLeave(Long id, StudentLeaveRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        StudentLeave leave = leaveRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Leave not found"));

        validateLeaveEditor(leave, effectiveSchoolId);

        String oldStatus = leave.getStatus();
        leave.setFromDate(request.fromDate());
        leave.setToDate(request.toDate());
        leave.setDays(request.days());
        leave.setReason(request.reason());
        leave.setReply(request.reply());
        
        if (request.status() != null && !request.status().isBlank()) {
            leave.setStatus(request.status());
        }
        if (request.attachmentFileId() != null) {
            leave.setAttachmentFileId(request.attachmentFileId());
        }
        if (request.attachmentFileName() != null) {
            leave.setAttachmentFileName(request.attachmentFileName());
        }
        if (request.attachmentUrl() != null) {
            leave.setAttachmentUrl(request.attachmentUrl());
        }

        StudentLeave saved = leaveRepository.save(leave);

        if (notificationService != null && saved.getStudent() != null && saved.getStatus() != null
                && !saved.getStatus().equalsIgnoreCase(oldStatus)) {
            notificationService.notifyStudentAndParents(
                    effectiveSchoolId,
                    saved.getStudent(),
                    NotificationType.STUDENT_LEAVE_STATUS_UPDATED,
                    NotificationPriority.HIGH,
                    "Student Leave",
                    "Leave " + saved.getStatus().toLowerCase() + " for " + saved.getStudent().getName() + ".",
                    "/app/leave?tab=student",
                    "View Leave Status",
                    "STUDENT_LEAVE",
                    String.valueOf(saved.getId()),
                    Map.of(
                            "leaveId", saved.getId(),
                            "studentId", saved.getStudent().getId(),
                            "status", saved.getStatus()
                    )
            );
        }

        return toResponse(saved);
    }

    @Transactional
    public StudentLeaveResponse replaceAttachment(Long id, Long schoolId, UUID previousFileId, UUID fileId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        StudentLeave leave = leaveRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Leave not found"));
        validateLeaveEditor(leave, effectiveSchoolId);

        if (Objects.equals(leave.getAttachmentFileId(), fileId)) {
            return toResponse(leave);
        }
        if (!Objects.equals(leave.getAttachmentFileId(), previousFileId)) {
            throw new ConflictException("The attachment changed. Reopen the leave request and try again.");
        }

        var file = fileManagementService.getFileMetadata(fileId);
        if (!effectiveSchoolId.equals(file.schoolId()) || file.status() != FileStatus.ACTIVE
                || file.entityType() != FileEntityType.STUDENT || file.category() != FileCategory.OTHER
                || !leave.getStudent().getId().equals(file.entityId())) {
            throw new ForbiddenException("Select a verified supporting document uploaded for this student.");
        }
        leave.setAttachmentFileId(file.id());
        leave.setAttachmentFileName(file.originalFileName());
        leave.setAttachmentUrl(null);
        return toResponse(leaveRepository.save(leave));
    }

    private void validateLeaveEditor(StudentLeave leave, Long effectiveSchoolId) {
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && currentUser.role() == UserRole.TEACHER) {
            List<ClassTeacherAssignmentResponse> assignments =
                    academicService.getMyClassTeacherAssignments(effectiveSchoolId);
            Long classId = leave.getStudent() != null && leave.getStudent().getSchoolClass() != null
                    ? leave.getStudent().getSchoolClass().getId() : null;
            Long sectionId = leave.getStudent() != null ? leave.getStudent().getSectionId() : null;

            boolean isAssigned = classId != null && assignments.stream().anyMatch(a ->
                    a.classId().equals(classId) && (a.sectionId() == null || a.sectionId().equals(sectionId))
            );
            if (!isAssigned) {
                throw new ForbiddenException("Teachers can only approve or reject leaves for their assigned class and section");
            }
        }
    }

    @Transactional
    public void deleteLeave(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        StudentLeave leave = leaveRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Leave not found"));
        AuthenticatedUser currentUser = authContextService.requireCurrentUser();
        if (currentUser.role() == UserRole.STUDENT || currentUser.role() == UserRole.PARENT) {
            Student student = leave.getStudent();
            boolean ownsRequest = student != null && (currentUser.role() == UserRole.STUDENT
                    ? currentUser.userId().equals(student.getUserId())
                    : studentParentRepository.findByIdParentUserIdAndStudentId(
                            currentUser.userId(), student.getId()).isPresent());
            if (!ownsRequest || !"PENDING".equalsIgnoreCase(leave.getStatus())) {
                throw new ForbiddenException("Only your own pending leave requests can be cancelled");
            }
        } else if (currentUser.role() != UserRole.SUPER_ADMIN
                && !authorizationService.hasPermission(effectiveSchoolId, currentUser.userId(),
                        "leave_management.student_leaves.edit")) {
            throw new ForbiddenException("Missing permission to delete student leave requests");
        }
        leaveRepository.delete(leave);
    }

    private StudentLeaveResponse toResponse(StudentLeave leave) {
        String classKey = leave.getStudent().getSchoolClass() != null ? leave.getStudent().getSchoolClass().getName() : "";
        Long classId = leave.getStudent().getSchoolClass() != null ? leave.getStudent().getSchoolClass().getId() : null;
        Long sectionId = leave.getStudent().getSectionId();
        return new StudentLeaveResponse(
                leave.getId(),
                leave.getSchool().getId(),
                leave.getStudent().getId(),
                leave.getStudent().getFirstName() + " " + leave.getStudent().getLastName(),
                leave.getStudent().getAdmissionNo(),
                classKey,
                leave.getApplyDate(),
                leave.getFromDate(),
                leave.getToDate(),
                leave.getDays(),
                leave.getReason(),
                leave.getStatus(),
                leave.getReply(),
                leave.getCreatedAt(),
                classId,
                sectionId,
                leave.getAttachmentFileId(),
                leave.getAttachmentFileName(),
                leave.getAttachmentUrl()
        );
    }
}
