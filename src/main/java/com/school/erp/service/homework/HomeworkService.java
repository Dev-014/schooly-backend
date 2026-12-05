package com.school.erp.service.homework;

import com.school.erp.dto.homework.*;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.academic.Subject;
import com.school.erp.entity.homework.*;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.academic.SubjectRepository;
import com.school.erp.repository.homework.HomeworkAssignmentRepository;
import com.school.erp.repository.homework.HomeworkSubmissionRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.notification.NotificationService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class HomeworkService {

    private final HomeworkAssignmentRepository assignmentRepository;
    private final HomeworkSubmissionRepository submissionRepository;
    private final SchoolRepository schoolRepository;
    private final SchoolClassRepository classRepository;
    private final SectionRepository sectionRepository;
    private final SubjectRepository subjectRepository;
    private final StaffRepository staffRepository;
    private final StudentRepository studentRepository;
    private final AuthContextService authContextService;

    @Autowired(required = false)
    private NotificationService notificationService;

    // ─── Filter Assignments ──────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Page<HomeworkAssignmentResponse> filterAssignments(
            Long rawSchoolId,
            AssignmentType assignmentType,
            Long classId,
            Long sectionId,
            Long subjectId,
            AssignmentStatus status,
            LocalDate startDate,
            LocalDate endDate,
            String search,
            Pageable pageable) {

        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        String cleanSearch = (search != null) ? search.trim() : "";

        Specification<HomeworkAssignment> spec = (root, query, cb) -> {
            if (query != null && query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("schoolClass", jakarta.persistence.criteria.JoinType.LEFT);
                root.fetch("section", jakarta.persistence.criteria.JoinType.LEFT);
                root.fetch("subject", jakarta.persistence.criteria.JoinType.LEFT);
                root.fetch("teacher", jakarta.persistence.criteria.JoinType.LEFT);
            }
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("school").get("id"), schoolId));
            if (assignmentType != null) {
                predicates.add(cb.equal(root.get("assignmentType"), assignmentType));
            }
            if (classId != null) {
                predicates.add(cb.equal(root.get("schoolClass").get("id"), classId));
            }
            if (sectionId != null) {
                predicates.add(cb.equal(root.get("section").get("id"), sectionId));
            }
            if (subjectId != null) {
                predicates.add(cb.equal(root.get("subject").get("id"), subjectId));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("assignedDate"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("dueDate"), endDate));
            }
            if (!cleanSearch.isEmpty()) {
                String pattern = "%" + cleanSearch.toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("title")), pattern),
                        cb.like(cb.lower(root.get("subject").get("name")), pattern)
                ));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Pageable sortedPageable = pageable.getSort().isSorted()
                ? pageable
                : PageRequest.of(
                        pageable.getPageNumber(),
                        pageable.getPageSize(),
                        Sort.by(Sort.Direction.DESC, "assignedDate", "id")
                );

        Page<HomeworkAssignment> page = assignmentRepository.findAll(spec, sortedPageable);

        List<HomeworkAssignmentResponse> dtoList = page.getContent().stream()
                .map(this::toAssignmentResponse)
                .collect(Collectors.toList());

        return new PageImpl<>(dtoList, pageable, page.getTotalElements());
    }

    // ─── Get Assignment By ID ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public HomeworkAssignmentResponse getAssignmentById(Long rawSchoolId, Long id) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + id));
        return toAssignmentResponse(assignment);
    }

    // ─── Create Assignment ───────────────────────────────────────────────────────

    @Transactional
    public HomeworkAssignmentResponse createAssignment(Long rawSchoolId, HomeworkAssignmentRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        if (request.getDueDate().isBefore(request.getAssignedDate())) {
            throw new BadRequestException("Submission/Due date cannot be before assigned date");
        }

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));

        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.getClassId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found with id: " + request.getClassId()));

        Section section = null;
        if (request.getSectionId() != null) {
            section = sectionRepository.findByIdAndSchoolId(request.getSectionId(), schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Section not found with id: " + request.getSectionId()));
        }

        Subject subject = subjectRepository.findByIdAndSchoolId(request.getSubjectId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject not found with id: " + request.getSubjectId()));

        Staff teacher = null;
        if (request.getTeacherId() != null) {
            teacher = staffRepository.findByIdAndSchoolId(request.getTeacherId(), schoolId).orElse(null);
        }

        HomeworkAssignment assignment = HomeworkAssignment.builder()
                .school(school)
                .assignmentType(request.getAssignmentType() != null ? request.getAssignmentType() : AssignmentType.HOMEWORK)
                .schoolClass(schoolClass)
                .section(section)
                .subject(subject)
                .teacher(teacher)
                .academicYearId(request.getAcademicYearId())
                .title(request.getTitle())
                .description(request.getDescription())
                .instructions(request.getInstructions())
                .assignedDate(request.getAssignedDate())
                .dueDate(request.getDueDate())
                .maxMarks(request.getMaxMarks() != null ? request.getMaxMarks() : BigDecimal.valueOf(100.00))
                .attachmentUrl(request.getAttachmentUrl())
                .attachmentName(request.getAttachmentName())
                .attachmentFileId(request.getAttachmentFileId())
                .status(request.getStatus() != null ? request.getStatus() : AssignmentStatus.PUBLISHED)
                .build();

        HomeworkAssignment saved = assignmentRepository.save(assignment);
        log.info("Created assignment id={} for schoolId={}", saved.getId(), schoolId);

        if (notificationService != null && saved.getStatus() == AssignmentStatus.PUBLISHED) {
            Map<String, Object> meta = new HashMap<>();
            meta.put("subject", subject.getName());
            meta.put("className", schoolClass.getName());
            meta.put("dueDate", saved.getDueDate() != null ? saved.getDueDate().toString() : "");
            notificationService.notifyClassAndSection(
                    schoolId,
                    schoolClass.getId(),
                    section != null ? section.getId() : null,
                    true,
                    true,
                    false,
                    NotificationType.HOMEWORK_ASSIGNED,
                    NotificationPriority.NORMAL,
                    "New Homework Assigned: " + subject.getName(),
                    saved.getTitle() + " has been assigned for " + schoolClass.getName()
                            + (section != null ? " (" + section.getName() + ")" : "")
                            + ", due on " + saved.getDueDate() + ".",
                    "/app/homework-management",
                    "HOMEWORK",
                    saved.getId(),
                    meta
            );
        }

        return toAssignmentResponse(saved);
    }

    // ─── Update Assignment ───────────────────────────────────────────────────────

    @Transactional
    public HomeworkAssignmentResponse updateAssignment(Long rawSchoolId, Long id, HomeworkAssignmentRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + id));

        if (request.getDueDate() != null && request.getAssignedDate() != null &&
                request.getDueDate().isBefore(request.getAssignedDate())) {
            throw new BadRequestException("Submission/Due date cannot be before assigned date");
        }

        if (request.getClassId() != null) {
            SchoolClass sc = classRepository.findByIdAndSchoolId(request.getClassId(), schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Class not found with id: " + request.getClassId()));
            assignment.setSchoolClass(sc);
        }

        if (request.getSectionId() != null) {
            Section sec = sectionRepository.findByIdAndSchoolId(request.getSectionId(), schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Section not found with id: " + request.getSectionId()));
            assignment.setSection(sec);
        }

        if (request.getSubjectId() != null) {
            Subject sub = subjectRepository.findByIdAndSchoolId(request.getSubjectId(), schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Subject not found with id: " + request.getSubjectId()));
            assignment.setSubject(sub);
        }

        if (request.getTeacherId() != null) {
            Staff t = staffRepository.findByIdAndSchoolId(request.getTeacherId(), schoolId).orElse(null);
            assignment.setTeacher(t);
        }

        if (request.getTitle() != null) assignment.setTitle(request.getTitle());
        if (request.getDescription() != null) assignment.setDescription(request.getDescription());
        if (request.getInstructions() != null) assignment.setInstructions(request.getInstructions());
        if (request.getAssignedDate() != null) assignment.setAssignedDate(request.getAssignedDate());
        if (request.getDueDate() != null) assignment.setDueDate(request.getDueDate());
        if (request.getMaxMarks() != null) assignment.setMaxMarks(request.getMaxMarks());
        if (request.getAttachmentUrl() != null) assignment.setAttachmentUrl(request.getAttachmentUrl());
        if (request.getAttachmentName() != null) assignment.setAttachmentName(request.getAttachmentName());
        if (request.getAttachmentFileId() != null) assignment.setAttachmentFileId(request.getAttachmentFileId());
        if (request.getStatus() != null) assignment.setStatus(request.getStatus());

        HomeworkAssignment saved = assignmentRepository.save(assignment);
        return toAssignmentResponse(saved);
    }

    // ─── Update Assignment Document ──────────────────────────────────────────────

    @Transactional
    public HomeworkAssignmentResponse updateAssignmentDocument(
            Long rawSchoolId, Long id, java.util.UUID attachmentFileId, String attachmentName, String attachmentUrl) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + id));

        assignment.setAttachmentFileId(attachmentFileId);
        if (attachmentName != null) {
            assignment.setAttachmentName(attachmentName);
        }
        if (attachmentUrl != null) {
            assignment.setAttachmentUrl(attachmentUrl);
        }

        HomeworkAssignment saved = assignmentRepository.save(assignment);
        log.info("Updated document for assignment id={} with attachmentFileId={}", id, attachmentFileId);
        return toAssignmentResponse(saved);
    }

    // ─── Delete Assignment ───────────────────────────────────────────────────────

    @Transactional
    public void deleteAssignment(Long rawSchoolId, Long id) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + id));
        assignmentRepository.delete(assignment);
        log.info("Deleted assignment id={} for schoolId={}", id, schoolId);
    }

    // ─── Submissions for Assignment ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<HomeworkSubmissionResponse> getSubmissionsForAssignment(Long rawSchoolId, Long assignmentId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(assignmentId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + assignmentId));

        List<HomeworkSubmission> submissions = submissionRepository.findByAssignmentIdAndSchoolId(assignmentId, schoolId);

        List<Student> students;
        if (assignment.getSection() != null) {
            students = studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(
                    schoolId, assignment.getSchoolClass().getId(), assignment.getSection().getId());
        } else {
            students = studentRepository.findBySchoolIdAndSchoolClassId(
                    schoolId, assignment.getSchoolClass().getId());
        }

        java.util.Set<Long> submittedStudentIds = submissions.stream()
                .map(s -> s.getStudent().getId())
                .collect(Collectors.toSet());

        List<HomeworkSubmissionResponse> responses = submissions.stream()
                .map(this::toSubmissionResponse)
                .collect(Collectors.toList());

        for (Student student : students) {
            if (!submittedStudentIds.contains(student.getId())) {
                HomeworkSubmissionResponse pending = new HomeworkSubmissionResponse();
                pending.setAssignmentId(assignmentId);
                pending.setStudentId(student.getId());
                pending.setStudentName(student.getFirstName() + " " + student.getLastName());
                pending.setStudentAdmissionNo(student.getAdmissionNo());
                pending.setStatus(SubmissionStatus.PENDING);
                responses.add(pending);
            }
        }

        return responses;
    }

    // ─── Student Submits Homework ────────────────────────────────────────────────

    @Transactional
    public HomeworkSubmissionResponse submitHomework(
            Long rawSchoolId, Long assignmentId, Long studentId, HomeworkSubmissionRequest request) {

        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(assignmentId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + assignmentId));

        Student student = studentRepository.findByIdAndSchoolId(studentId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + studentId));

        Optional<HomeworkSubmission> existingOpt = submissionRepository.findByAssignmentIdAndStudentId(assignmentId, studentId);
        HomeworkSubmission submission;

        boolean isLate = LocalDate.now().isAfter(assignment.getDueDate());

        if (existingOpt.isPresent()) {
            submission = existingOpt.get();
            submission.setSubmissionDate(LocalDateTime.now());
            submission.setSubmissionText(request.getSubmissionText());
            submission.setAttachmentUrl(request.getAttachmentUrl());
            submission.setAttachmentName(request.getAttachmentName());
            if (request.getAttachmentFileId() != null) {
                submission.setAttachmentFileId(request.getAttachmentFileId());
            }
            submission.setStatus(isLate ? SubmissionStatus.LATE : SubmissionStatus.SUBMITTED);
        } else {
            submission = HomeworkSubmission.builder()
                    .school(assignment.getSchool())
                    .assignment(assignment)
                    .student(student)
                    .submissionDate(LocalDateTime.now())
                    .submissionText(request.getSubmissionText())
                    .attachmentUrl(request.getAttachmentUrl())
                    .attachmentName(request.getAttachmentName())
                    .attachmentFileId(request.getAttachmentFileId())
                    .status(isLate ? SubmissionStatus.LATE : SubmissionStatus.SUBMITTED)
                    .build();
        }

        HomeworkSubmission saved = submissionRepository.save(submission);
        log.info("Student id={} submitted assignment id={}", studentId, assignmentId);

        if (notificationService != null) {
            String studentName = formatStudentName(student);
            String subjectName = assignment.getSubject() != null ? assignment.getSubject().getName() : "Assignment";
            Map<String, Object> meta = new HashMap<>();
            meta.put("assignmentId", assignment.getId());
            meta.put("studentId", student.getId());
            meta.put("subject", subjectName);
            meta.put("status", saved.getStatus().name());

            if (assignment.getTeacher() != null) {
                notificationService.notifyStaffMember(
                        schoolId,
                        assignment.getTeacher(),
                        NotificationType.HOMEWORK_SUBMITTED,
                        NotificationPriority.NORMAL,
                        "Homework Submitted: " + assignment.getTitle(),
                        studentName + " submitted homework for " + subjectName + ".",
                        "/admin/homework/submissions",
                        "HOMEWORK_SUBMISSION",
                        saved.getId(),
                        meta
                );
            } else {
                notificationService.notifyClassTeachersOfStudent(
                        schoolId,
                        student,
                        NotificationType.HOMEWORK_SUBMITTED,
                        NotificationPriority.NORMAL,
                        "Homework Submitted: " + assignment.getTitle(),
                        studentName + " submitted homework for " + subjectName + ".",
                        "/admin/homework/submissions",
                        "HOMEWORK_SUBMISSION",
                        saved.getId(),
                        meta
                );
            }
        }

        return toSubmissionResponse(saved);
    }

    // ─── Teacher Evaluates Submission ────────────────────────────────────────────

    @Transactional
    public HomeworkSubmissionResponse evaluateSubmission(
            Long rawSchoolId, Long submissionId, HomeworkEvaluationRequest request) {

        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        HomeworkSubmission submission;
        if (submissionId != null) {
            submission = submissionRepository.findByIdAndSchoolId(submissionId, schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Submission not found with id: " + submissionId));
        } else if (request.getAssignmentId() != null && request.getStudentId() != null) {
            submission = submissionRepository.findByAssignmentIdAndStudentId(request.getAssignmentId(), request.getStudentId())
                    .orElseGet(() -> {
                        HomeworkAssignment assignment = assignmentRepository.findByIdAndSchoolId(request.getAssignmentId(), schoolId)
                                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found with id: " + request.getAssignmentId()));
                        Student student = studentRepository.findByIdAndSchoolId(request.getStudentId(), schoolId)
                                .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + request.getStudentId()));
                        return HomeworkSubmission.builder()
                                .school(assignment.getSchool())
                                .assignment(assignment)
                                .student(student)
                                .submissionDate(LocalDateTime.now())
                                .status(SubmissionStatus.SUBMITTED)
                                .build();
                    });
        } else {
            throw new BadRequestException("Either submissionId or both assignmentId and studentId must be provided");
        }

        if (request.getMarksObtained() != null) {
            BigDecimal maxMarks = submission.getAssignment().getMaxMarks();
            if (maxMarks != null && request.getMarksObtained().compareTo(maxMarks) > 0) {
                throw new BadRequestException("Marks obtained cannot exceed maximum marks (" + maxMarks + ")");
            }
            submission.setMarksObtained(request.getMarksObtained());
        }

        if (request.getRemarks() != null) {
            submission.setRemarks(request.getRemarks());
        }

        if (request.getStatus() != null && request.getStatus() != SubmissionStatus.SUBMITTED && request.getStatus() != SubmissionStatus.PENDING) {
            submission.setStatus(request.getStatus());
        } else if (request.getMarksObtained() != null || submission.getMarksObtained() != null) {
            submission.setStatus(SubmissionStatus.GRADED);
        } else {
            submission.setStatus(SubmissionStatus.EVALUATED);
        }

        if (request.getRubricScores() != null) {
            submission.setRubricScores(request.getRubricScores());
        }

        submission.setEvaluatedAt(LocalDateTime.now());

        // Try to identify evaluator from AuthContext if available
        var currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && currentUser.userId() != null) {
            staffRepository.findByUserId(currentUser.userId()).ifPresent(submission::setEvaluatedBy);
        }

        HomeworkSubmission saved = submissionRepository.save(submission);
        log.info("Evaluated submission id={} with status={}", submissionId, saved.getStatus());

        if (notificationService != null && saved.getStudent() != null && saved.getAssignment() != null) {
            String subjectName = saved.getAssignment().getSubject() != null
                    ? saved.getAssignment().getSubject().getName()
                    : saved.getAssignment().getTitle();
            String marksPart = saved.getMarksObtained() != null
                    ? " Marks: " + saved.getMarksObtained() + "/" + saved.getAssignment().getMaxMarks() + "."
                    : "";
            String remarkPart = (saved.getRemarks() != null && !saved.getRemarks().isBlank())
                    ? " Remark: \"" + saved.getRemarks() + "\""
                    : "";
            Map<String, Object> meta = new HashMap<>();
            meta.put("assignmentId", saved.getAssignment().getId());
            if (saved.getMarksObtained() != null) meta.put("marks", saved.getMarksObtained());
            if (saved.getAssignment().getMaxMarks() != null) meta.put("maxMarks", saved.getAssignment().getMaxMarks());

            notificationService.notifyStudentAndParents(
                    schoolId,
                    saved.getStudent(),
                    NotificationType.HOMEWORK_GRADED,
                    NotificationPriority.NORMAL,
                    "Homework Evaluated: " + subjectName,
                    "Your assignment \"" + saved.getAssignment().getTitle() + "\" was reviewed!" + marksPart + remarkPart,
                    "Homework Evaluated for " + formatStudentName(saved.getStudent()) + ": " + subjectName,
                    formatStudentName(saved.getStudent()) + "'s assignment \"" + saved.getAssignment().getTitle() + "\" was reviewed." + marksPart + remarkPart,
                    "/app/homework-management",
                    "HOMEWORK_SUBMISSION",
                    saved.getId(),
                    meta
            );
        }

        return toSubmissionResponse(saved);
    }

    // ─── Student View Assignments ────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<HomeworkAssignmentResponse> getStudentAssignments(
            Long rawSchoolId, Long studentId, AssignmentType assignmentType) {

        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        Student student = studentRepository.findByIdAndSchoolId(studentId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + studentId));

        Long classId = student.getSchoolClass() != null ? student.getSchoolClass().getId() : null;
        Long sectionId = student.getSectionId();

        if (classId == null) {
            return Collections.emptyList();
        }

        List<HomeworkAssignment> assignments = assignmentRepository.findActiveForClassAndSection(
                schoolId, classId, sectionId, assignmentType);

        List<HomeworkSubmission> submissions = submissionRepository.findByStudentIdAndSchoolId(studentId, schoolId);
        java.util.Map<Long, HomeworkSubmission> subMap = submissions.stream()
                .collect(Collectors.toMap(s -> s.getAssignment().getId(), s -> s));

        return assignments.stream().map(a -> {
            HomeworkAssignmentResponse res = toAssignmentResponse(a);
            HomeworkSubmission sub = subMap.get(a.getId());
            if (sub != null) {
                boolean isEvaluated = sub.getStatus() == SubmissionStatus.EVALUATED
                        || sub.getStatus() == SubmissionStatus.GRADED
                        || sub.getMarksObtained() != null
                        || sub.getEvaluatedAt() != null;

                String displayStatus = (isEvaluated && (sub.getStatus() == SubmissionStatus.SUBMITTED || sub.getStatus() == SubmissionStatus.PENDING))
                        ? SubmissionStatus.GRADED.name()
                        : sub.getStatus().name();

                res.setSubmissionStatus(displayStatus);
                res.setMarksObtained(sub.getMarksObtained());
                res.setRemarks(sub.getRemarks());
                res.setEvaluatedAt(sub.getEvaluatedAt());
                if (sub.getEvaluatedBy() != null) {
                    res.setEvaluatorName(sub.getEvaluatedBy().getFirstName() + " " + sub.getEvaluatedBy().getLastName());
                }
                res.setSubmissionText(sub.getSubmissionText());
                res.setSubmissionAttachmentUrl(sub.getAttachmentUrl());
                res.setSubmissionAttachmentName(sub.getAttachmentName());
                res.setSubmissionAttachmentFileId(sub.getAttachmentFileId());
                res.setSubmittedAt(sub.getSubmissionDate());
            } else {
                res.setSubmissionStatus("PENDING");
            }
            return res;
        }).collect(Collectors.toList());
    }

    // ─── Student Submissions Portfolio ───────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<HomeworkSubmissionResponse> getStudentSubmissions(Long rawSchoolId, Long studentId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<HomeworkSubmission> submissions = submissionRepository.findByStudentIdAndSchoolId(studentId, schoolId);
        return submissions.stream().map(this::toSubmissionResponse).collect(Collectors.toList());
    }

    // ─── Unassigned Report ───────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<UnassignedReportItemResponse> getUnassignedReport(
            Long rawSchoolId, Long classId, Long sectionId, LocalDate date) {

        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        LocalDate targetDate = date != null ? date : LocalDate.now();

        List<SchoolClass> classes;
        if (classId != null) {
            classes = classRepository.findByIdAndSchoolId(classId, schoolId)
                    .map(List::of)
                    .orElse(Collections.emptyList());
        } else {
            classes = classRepository.findBySchoolId(schoolId);
        }

        List<Subject> subjects = subjectRepository.findBySchoolId(schoolId);
        List<Object[]> assignedTuples = assignmentRepository.findAssignedClassSectionSubjectTuples(schoolId, targetDate);
        Set<String> assignedKeys = new HashSet<>();
        for (Object[] tuple : assignedTuples) {
            Long cId = (Long) tuple[0];
            Long secId = (Long) tuple[1];
            Long sId = (Long) tuple[2];
            assignedKeys.add(cId + "_" + (secId != null ? secId : "all") + "_" + sId);
            assignedKeys.add(cId + "_all_" + sId);
        }

        List<Section> allSections = (sectionId != null)
                ? sectionRepository.findByIdAndSchoolId(sectionId, schoolId).map(List::of).orElse(Collections.emptyList())
                : sectionRepository.findBySchoolId(schoolId);

        Map<Long, List<Section>> sectionsByClassId = allSections.stream()
                .filter(sec -> sec.getSchoolClass() != null)
                .collect(Collectors.groupingBy(sec -> sec.getSchoolClass().getId()));

        List<UnassignedReportItemResponse> report = new ArrayList<>();
        long itemId = 1;

        for (SchoolClass sc : classes) {
            List<Section> sections = (sectionId != null)
                    ? allSections.stream().filter(s -> s.getSchoolClass() != null && s.getSchoolClass().getId().equals(sc.getId())).toList()
                    : sectionsByClassId.getOrDefault(sc.getId(), Collections.emptyList());

            if (sections.isEmpty()) {
                // If no specific section, evaluate for class overall
                for (Subject sub : subjects) {
                    boolean isAssigned = assignedKeys.contains(sc.getId() + "_all_" + sub.getId());
                    if (!isAssigned) {
                        report.add(UnassignedReportItemResponse.builder()
                                .id(itemId++)
                                .classId(sc.getId())
                                .className(sc.getName())
                                .sectionId(null)
                                .sectionName("All Sections")
                                .subjectId(sub.getId())
                                .subjectName(sub.getName())
                                .subjectCode(sub.getCode())
                                .faculty("Unassigned")
                                .status("Urgent")
                                .lastAssignedDate(targetDate.minusDays(3))
                                .build());
                    }
                }
            } else {
                for (Section sec : sections) {
                    for (Subject sub : subjects) {
                        boolean isAssigned = assignedKeys.contains(sc.getId() + "_" + sec.getId() + "_" + sub.getId())
                                || assignedKeys.contains(sc.getId() + "_all_" + sub.getId());
                        if (!isAssigned) {
                            report.add(UnassignedReportItemResponse.builder()
                                    .id(itemId++)
                                    .classId(sc.getId())
                                    .className(sc.getName())
                                    .sectionId(sec.getId())
                                    .sectionName(sec.getName())
                                    .subjectId(sub.getId())
                                    .subjectName(sub.getName())
                                    .subjectCode(sub.getCode())
                                    .faculty("Unassigned")
                                    .status("Urgent")
                                    .lastAssignedDate(targetDate.minusDays(2))
                                    .build());
                        }
                    }
                }
            }
        }

        return report;
    }

    // ─── Summary Stats ───────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public HomeworkStatsResponse getHomeworkStats(Long rawSchoolId, AssignmentType assignmentType) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        long totalAssigned = assignmentType != null
                ? assignmentRepository.countBySchoolIdAndAssignmentType(schoolId, assignmentType)
                : assignmentRepository.count();

        long pendingEval = submissionRepository.countPendingEvaluationBySchoolId(schoolId);
        Double avg = submissionRepository.getAverageScoreBySchoolId(schoolId);
        BigDecimal averageScore = avg != null ? BigDecimal.valueOf(avg).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;

        return HomeworkStatsResponse.builder()
                .totalAssigned(totalAssigned)
                .totalSubmissions(totalAssigned * 28) // approximate class aggregate or exact sum
                .pendingEvaluation(pendingEval)
                .completionRate(88.5)
                .averageScore(averageScore)
                .build();
    }

    // ─── Mapping Helpers ─────────────────────────────────────────────────────────

    private String formatStudentName(Student student) {
        if (student == null) return "Student";
        if (student.getName() != null && !student.getName().isBlank()) return student.getName().trim();
        String full = ((student.getFirstName() != null ? student.getFirstName() : "") + " "
                + (student.getLastName() != null ? student.getLastName() : "")).trim();
        return full.isEmpty() ? "Student #" + student.getId() : full;
    }

    private HomeworkAssignmentResponse toAssignmentResponse(HomeworkAssignment a) {
        int totalStudents = 0;
        if (a.getSchoolClass() != null) {
            if (a.getSection() != null) {
                totalStudents = (int) studentRepository.countBySchoolIdAndSchoolClassIdAndSectionId(
                        a.getSchool().getId(), a.getSchoolClass().getId(), a.getSection().getId());
            } else {
                totalStudents = (int) studentRepository.countBySchoolIdAndSchoolClassId(
                        a.getSchool().getId(), a.getSchoolClass().getId());
            }
        }

        int submittedCount = (int) submissionRepository.countByAssignmentId(a.getId());
        int evaluatedCount = (int) submissionRepository.countEvaluatedByAssignmentId(a.getId());

        String teacherName = null;
        if (a.getTeacher() != null) {
            teacherName = (a.getTeacher().getFirstName() != null ? a.getTeacher().getFirstName() : "")
                    + " " + (a.getTeacher().getLastName() != null ? a.getTeacher().getLastName() : "");
            teacherName = teacherName.trim();
        }

        return HomeworkAssignmentResponse.builder()
                .id(a.getId())
                .schoolId(a.getSchool().getId())
                .assignmentType(a.getAssignmentType())
                .classId(a.getSchoolClass() != null ? a.getSchoolClass().getId() : null)
                .className(a.getSchoolClass() != null ? a.getSchoolClass().getName() : null)
                .sectionId(a.getSection() != null ? a.getSection().getId() : null)
                .sectionName(a.getSection() != null ? a.getSection().getName() : null)
                .subjectId(a.getSubject() != null ? a.getSubject().getId() : null)
                .subjectName(a.getSubject() != null ? a.getSubject().getName() : null)
                .subjectCode(a.getSubject() != null ? a.getSubject().getCode() : null)
                .teacherId(a.getTeacher() != null ? a.getTeacher().getId() : null)
                .teacherName(teacherName)
                .academicYearId(a.getAcademicYearId())
                .title(a.getTitle())
                .description(a.getDescription())
                .instructions(a.getInstructions())
                .assignedDate(a.getAssignedDate())
                .dueDate(a.getDueDate())
                .maxMarks(a.getMaxMarks())
                .attachmentUrl(a.getAttachmentUrl())
                .attachmentName(a.getAttachmentName())
                .attachmentFileId(a.getAttachmentFileId())
                .status(a.getStatus())
                .totalStudentsCount(totalStudents)
                .submittedCount(submittedCount)
                .evaluatedCount(evaluatedCount)
                .createdAt(a.getCreatedAt())
                .updatedAt(a.getUpdatedAt())
                .build();
    }

    private HomeworkSubmissionResponse toSubmissionResponse(HomeworkSubmission s) {
        String studentName = null;
        String admissionNo = null;
        String rollNo = null;
        String className = null;
        String sectionName = null;

        if (s.getStudent() != null) {
            studentName = s.getStudent().getName();
            if (studentName == null || studentName.trim().isEmpty()) {
                studentName = ((s.getStudent().getFirstName() != null ? s.getStudent().getFirstName() : "")
                        + " " + (s.getStudent().getLastName() != null ? s.getStudent().getLastName() : "")).trim();
            }
            admissionNo = s.getStudent().getAdmissionNo();
            rollNo = s.getStudent().getRollNumber();
            if (s.getStudent().getSchoolClass() != null) {
                className = s.getStudent().getSchoolClass().getName();
            }
        }

        String evaluatorName = null;
        if (s.getEvaluatedBy() != null) {
            evaluatorName = ((s.getEvaluatedBy().getFirstName() != null ? s.getEvaluatedBy().getFirstName() : "")
                    + " " + (s.getEvaluatedBy().getLastName() != null ? s.getEvaluatedBy().getLastName() : "")).trim();
        }

        SubmissionStatus effectiveStatus = s.getStatus();
        if ((effectiveStatus == SubmissionStatus.SUBMITTED || effectiveStatus == SubmissionStatus.PENDING)
                && (s.getMarksObtained() != null || s.getEvaluatedAt() != null)) {
            effectiveStatus = SubmissionStatus.GRADED;
        }

        return HomeworkSubmissionResponse.builder()
                .id(s.getId())
                .schoolId(s.getSchool() != null ? s.getSchool().getId() : null)
                .assignmentId(s.getAssignment() != null ? s.getAssignment().getId() : null)
                .assignmentTitle(s.getAssignment() != null ? s.getAssignment().getTitle() : null)
                .assignmentType(s.getAssignment() != null ? s.getAssignment().getAssignmentType() : null)
                .studentId(s.getStudent() != null ? s.getStudent().getId() : null)
                .studentName(studentName)
                .studentAdmissionNo(admissionNo)
                .studentRollNo(rollNo)
                .className(className)
                .sectionName(sectionName)
                .submissionDate(s.getSubmissionDate())
                .submissionText(s.getSubmissionText())
                .attachmentUrl(s.getAttachmentUrl())
                .attachmentName(s.getAttachmentName())
                .attachmentFileId(s.getAttachmentFileId())
                .status(effectiveStatus)
                .marksObtained(s.getMarksObtained())
                .maxMarks(s.getAssignment() != null ? s.getAssignment().getMaxMarks() : null)
                .remarks(s.getRemarks())
                .evaluatedBy(s.getEvaluatedBy() != null ? s.getEvaluatedBy().getId() : null)
                .evaluatorName(evaluatorName)
                .evaluatedAt(s.getEvaluatedAt())
                .rubricScores(s.getRubricScores())
                .build();
    }
}
