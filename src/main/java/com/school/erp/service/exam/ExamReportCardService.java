package com.school.erp.service.exam;

import com.school.erp.dto.exam.*;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.exam.ExamReportCard;
import com.school.erp.entity.exam.ExamReportCardBatch;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.exam.ExamTerm;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.exception.BadRequestException;
import com.school.erp.entity.exam.ExamTeacherRemark;
import com.school.erp.repository.exam.ExamTeacherRemarkRepository;
import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.exam.ExamReportCardBatchRepository;
import com.school.erp.repository.exam.ExamReportCardRepository;
import com.school.erp.repository.exam.ExamSetupRepository;
import com.school.erp.repository.exam.ExamTermRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import com.school.erp.entity.exam.ExamMark;
import com.school.erp.repository.exam.ExamMarkRepository;
import java.math.RoundingMode;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExamReportCardService {

    private final AuthContextService authContextService;
    private final ExamReportCardRepository examReportCardRepository;
    private final ExamReportCardBatchRepository examReportCardBatchRepository;
    private final ExamTermRepository examTermRepository;
    private final ExamSetupRepository examSetupRepository;
    private final SchoolRepository schoolRepository;
    private final SchoolClassRepository schoolClassRepository;
    private final SectionRepository sectionRepository;
    private final StudentRepository studentRepository;
    private final ExamMarkRepository examMarkRepository;
    private final ExamTeacherRemarkRepository teacherRemarkRepository;
    private final ExamResultCalculator resultCalculator;
    private final com.school.erp.repository.academic.AcademicYearRepository academicYearRepository;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Transactional(readOnly = true)
    public ReportCardQueueStatusResponse getQueueStatus(Long rawSchoolId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        return examReportCardBatchRepository
                .findFirstBySchoolIdAndStatusOrderByCreatedAtDesc(schoolId, "PROCESSING")
                .map(batch -> ReportCardQueueStatusResponse.builder()
                        .batchName("Batch Processing")
                        .progressPercent(batch.getProgressPercent())
                        .processedCount(batch.getProcessedCount())
                        .totalCount(batch.getTotalCount())
                        .status(batch.getStatus())
                        .realTimeUpdate(true)
                        .description(batch.getProcessedCount() + " of " + batch.getTotalCount() + " reports generated successfully...")
                        .build())
                .orElseGet(() -> ReportCardQueueStatusResponse.builder()
                        .batchName("No Active Batch")
                        .progressPercent(BigDecimal.ZERO)
                        .processedCount(0)
                        .totalCount(0)
                        .status("NOT_STARTED")
                        .realTimeUpdate(true)
                        .description("No batches currently processing.")
                        .build());
    }

    @Transactional(readOnly = true)
    public List<RecentlyGeneratedBatchResponse> getRecentlyGenerated(Long rawSchoolId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        List<ExamReportCardBatch> batches = examReportCardBatchRepository
                .findTop5BySchoolIdOrderByCreatedAtDesc(schoolId);

        if (!batches.isEmpty()) {
            return batches.stream().map(b -> {
                String color = "GREEN";
                if (b.getBatchName() != null && b.getBatchName().toLowerCase().contains("finals")) {
                    color = "PURPLE";
                }
                String timeAgo = "Generated recently";
                if (b.getCreatedAt() != null) {
                    timeAgo = "Generated recently";
                }
                return RecentlyGeneratedBatchResponse.builder()
                        .id(b.getId())
                        .title(b.getBatchName())
                        .relativeTime(timeAgo)
                        .iconColor(color)
                        .status(b.getStatus())
                        .build();
            }).collect(Collectors.toList());
        }

        return List.of();
    }

    @Transactional(readOnly = true)
    public ReportCardCriteriaCountResponse getCriteriaStudentCount(
            Long rawSchoolId, Long termId, Long examSetupId, Long classId, Long sectionId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        long count = 0;
        if (classId != null) {
            if (sectionId != null) {
                count = studentRepository.countBySchoolIdAndSchoolClassIdAndSectionId(schoolId, classId, sectionId);
            } else {
                count = studentRepository.countBySchoolIdAndSchoolClassId(schoolId, classId);
            }
        }

        return ReportCardCriteriaCountResponse.builder()
                .studentCount(count)
                .readyForGeneration(count > 0)
                .message(count == 0 ? "No students match the selected criteria."
                        : count + " students identified in the selected criteria.")
                .build();
    }

    @Transactional
    public ReportCardQueueStatusResponse generateReportCards(
            Long rawSchoolId, GenerateReportCardRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));

        ExamTerm term = examTermRepository.lockForReportGeneration(request.getTermId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam term not found with id: " + request.getTermId()));

        SchoolClass sc = schoolClassRepository.findByIdAndSchoolId(request.getClassId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found with id: " + request.getClassId()));

        Section sec = request.getSectionId() == null ? null
                : sectionRepository.findByIdAndSchoolId(request.getSectionId(), schoolId)
                        .filter(section -> sc.getId().equals(section.getSchoolClass().getId()))
                        .orElseThrow(() -> new BadRequestException("Section is outside the selected class"));

        String mode = request.getMode() == null ? "TERM_WISE" : request.getMode();
        boolean examWise = "EXAM_WISE".equals(mode);
        if ((!examWise && !"TERM_WISE".equals(mode)) || examWise != (request.getExamSetupId() != null)) {
            throw new BadRequestException("Select an examination for exam-wise generation only");
        }
        ExamSetup setup = !examWise ? null
                : examSetupRepository.findByIdAndSchoolId(request.getExamSetupId(), schoolId)
                        .filter(exam -> term.getId().equals(exam.getTerm().getId()))
                        .orElseThrow(() -> new BadRequestException("Examination is outside the selected term"));

        List<Student> students = sec == null
                ? studentRepository.findBySchoolIdAndSchoolClassId(schoolId, sc.getId())
                : studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, sc.getId(), sec.getId());
        ExamResultCalculator.Scale scale = resultCalculator.loadScale(schoolId, sc.getName());
        List<Long> studentIds = students.stream().map(Student::getId).toList();
        List<ExamMark> marks = studentIds.isEmpty() ? List.of() : examWise
                ? examMarkRepository.findBySchoolIdAndExamSetupIdAndStudentIdIn(schoolId, setup.getId(), studentIds)
                : examMarkRepository.findBySchoolIdAndExamSetupTermIdAndStudentIdIn(schoolId, term.getId(), studentIds);
        Map<Long, List<ExamMark>> marksByStudent = marks.stream()
                .collect(Collectors.groupingBy(mark -> mark.getStudent().getId()));
        Map<Long, List<SubjectMarkInfo>> results = new java.util.LinkedHashMap<>();
        for (Student student : students) {
            List<SubjectMarkInfo> subjects = scale.subjects(marksByStudent.getOrDefault(student.getId(), List.of()));
            if (!subjects.isEmpty()) {
                results.put(student.getId(), subjects);
            }
        }

        int totalCount = students.size();
        int processedCount = results.size();
        if (processedCount == 0) {
            return generationStatus(totalCount, 0);
        }

        String batchName = sc.getName() + (sec != null ? " - Sec " + sec.getName() : "");
        ExamReportCardBatch batch = new ExamReportCardBatch();
        batch.setSchool(school);
        batch.setBatchName(batchName);
        batch.setTerm(term);
        batch.setExamSetup(setup);
        batch.setSchoolClass(sc);
        batch.setSection(sec);
        batch.setGenerationMode(mode);
        batch.setTemplateName(request.getTemplateName() != null ? request.getTemplateName() : "Classic CBSE Standard");
        batch.setTotalCount(totalCount);
        batch.setProcessedCount(processedCount);
        batch.setProgressPercent(new BigDecimal("100.00"));
        batch.setStatus("COMPLETED");
        batch.setCompletedAt(LocalDateTime.now());
        ExamReportCardBatch savedBatch = examReportCardBatchRepository.save(batch);

        for (Student student : students) {
            List<SubjectMarkInfo> subjects = results.get(student.getId());
            if (subjects == null) continue;

            var existing = examWise
                    ? examReportCardRepository.findBySchoolIdAndTermIdAndStudentIdAndGenerationModeAndExamSetupId(
                            schoolId, term.getId(), student.getId(), mode, setup.getId())
                    : examReportCardRepository.findBySchoolIdAndTermIdAndStudentIdAndGenerationMode(
                            schoolId, term.getId(), student.getId(), mode);
            ExamReportCard card = existing.orElseGet(ExamReportCard::new);
            card.setSchool(school);
            card.setTerm(term);
            card.setExamSetup(setup);
            card.setSchoolClass(sc);
            card.setSection(sec != null ? sec : student.getSectionId() == null ? null
                    : sectionRepository.findByIdAndSchoolId(student.getSectionId(), schoolId).orElse(null));
            card.setStudent(student);
            card.setGenerationMode(mode);
            card.setTemplateName(batch.getTemplateName());
            BigDecimal total = subjects.stream().map(SubjectMarkInfo::getObtainedMarks)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal max = subjects.stream().map(SubjectMarkInfo::getMaxMarks)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal percentage = ExamResultCalculator.percentage(total, max);
            card.setTotalMarks(total);
            card.setMaxMarks(max);
            card.setPercentage(percentage);
            card.setGrade(scale.grade(percentage));
            card.setDivision(scale.division(percentage));
            card.setSubjectSnapshot(subjects);
            card.setTeacherRemarks(teacherRemarkRepository
                    .findBySchoolIdAndTermIdAndStudentId(schoolId, term.getId(), student.getId())
                    .map(ExamTeacherRemark::getTeacherRemarks).orElse(null));
            card.setStatus("GENERATED");
            card.setBatchId(savedBatch.getId());
            card.setFileUrl(null);
            examReportCardRepository.save(card);

            if (notificationService != null) {
                String examLabel = examWise ? setup.getName() : term.getName();
                notificationService.notifyStudentAndParents(schoolId, student,
                        NotificationType.EXAM_RESULT_PUBLISHED, NotificationPriority.HIGH,
                        "Exam Results Published", "Your report card for " + examLabel + " is now published.",
                        "/app/student-portal-exams", "View Report Card", "EXAM_REPORT_CARD",
                        String.valueOf(card.getId()), Map.of("termId", term.getId()));
            }
        }
        return generationStatus(totalCount, processedCount);
    }

    private ReportCardQueueStatusResponse generationStatus(int totalCount, int processedCount) {
        return ReportCardQueueStatusResponse.builder()
                .batchName("Batch Processing")
                .progressPercent(processedCount == 0 ? BigDecimal.ZERO : new BigDecimal("100.00"))
                .processedCount(processedCount)
                .totalCount(totalCount)
                .status("COMPLETED")
                .realTimeUpdate(true)
                .description(processedCount + " of " + totalCount + " reports generated successfully.")
                .build();
    }

    public List<ReportCardTemplateResponse> getTemplates() {
        return List.of(
                ReportCardTemplateResponse.builder()
                        .id("tpl_cbse_standard")
                        .name("Classic CBSE Standard")
                        .description("Official bilingual format with scholastic and co-scholastic grades")
                        .previewUrl("/assets/templates/classic-cbse.png")
                        .isDefault(true)
                        .build(),
                ReportCardTemplateResponse.builder()
                        .id("tpl_modern_semester")
                        .name("Modern Minimalist Semester")
                        .description("Clean card layout featuring subject progress charts and teacher signatures")
                        .previewUrl("/assets/templates/modern-semester.png")
                        .isDefault(false)
                        .build(),
                ReportCardTemplateResponse.builder()
                        .id("tpl_dual_term")
                        .name("Dual-Term Comprehensive")
                        .description("Two-term comparative analysis with percentile radar")
                        .previewUrl("/assets/templates/dual-term.png")
                        .isDefault(false)
                        .build()
        );
    }

    @Transactional(readOnly = true)
    public List<StudentReportCardResponse> getStudentReportCards(Long rawSchoolId, Long studentId) {
        return getStudentReportCards(rawSchoolId, studentId, null);
    }

    private com.school.erp.entity.academic.AcademicYear resolveAcademicYear(ExamTerm term, Long schoolId) {
        if (term != null && term.getAcademicYear() != null) {
            return term.getAcademicYear();
        }
        if (schoolId != null) {
            return academicYearRepository.findBySchoolId(schoolId).stream()
                    .filter(y -> "ACTIVE".equalsIgnoreCase(y.getStatus()))
                    .findFirst()
                    .orElse(null);
        }
        return null;
    }

    @Transactional(readOnly = true)
    public List<StudentReportCardResponse> getStudentReportCards(Long rawSchoolId, Long studentId, Long requestedAcademicYearId) {
        return getStudentReportCards(rawSchoolId, studentId, requestedAcademicYearId, null, null);
    }

    @Transactional(readOnly = true)
    public List<StudentReportCardResponse> getStudentReportCards(
            Long rawSchoolId, Long studentId, Long requestedAcademicYearId, Long requestedTermId, Long requestedExamSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamReportCard> cards = examReportCardRepository.findBySchoolIdAndStudentId(schoolId, studentId);

        return cards.stream()
                    .filter(c -> "GENERATED".equals(c.getStatus()) || "ISSUED".equals(c.getStatus()))
                    .filter(c -> {
                        if (requestedAcademicYearId != null) {
                            com.school.erp.entity.academic.AcademicYear ay = resolveAcademicYear(c.getTerm(), schoolId);
                            if (ay == null || !requestedAcademicYearId.equals(ay.getId())) return false;
                        }
                        if (requestedTermId != null && (c.getTerm() == null || !requestedTermId.equals(c.getTerm().getId()))) {
                            return false;
                        }
                        if (requestedExamSetupId != null && (c.getExamSetup() == null || !requestedExamSetupId.equals(c.getExamSetup().getId()))) {
                            return false;
                        }
                        return true;
                    })
                    .map(card -> toStudentResponse(card, schoolId)).toList();
    }

    @Transactional(readOnly = true)
    public StudentReportCardResponse getPublishedReportCard(Long rawSchoolId, Long studentId, Long cardId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        return examReportCardRepository.findByIdAndSchoolId(cardId, schoolId)
                .filter(card -> studentId.equals(card.getStudent().getId()))
                .filter(card -> "GENERATED".equals(card.getStatus()) || "ISSUED".equals(card.getStatus()))
                .map(card -> toStudentResponse(card, schoolId))
                .orElseThrow(() -> new ResourceNotFoundException("Published report card not found"));
    }

    private StudentReportCardResponse toStudentResponse(ExamReportCard c, Long schoolId) {
        var ay = resolveAcademicYear(c.getTerm(), schoolId);
        Long ayId = ay != null ? ay.getId() : null;
        String ayName = ay == null ? "Current Session"
                : ay.getDisplayName() != null ? ay.getDisplayName() : ay.getName();
        boolean isCurrent = ay == null || "ACTIVE".equalsIgnoreCase(ay.getStatus());
        Long termId = c.getTerm().getId();

        return StudentReportCardResponse.builder()
                .id(c.getId())
                .studentId(c.getStudent().getId())
                .studentName(c.getStudent().getName())
                .rollNo(c.getStudent().getRollNumber())
                .admissionNo(c.getStudent().getAdmissionNo())
                .className(c.getSchoolClass().getName())
                .sectionName(c.getSection() != null ? c.getSection().getName() : "")
                .termName(c.getTerm().getName())
                .examName(c.getExamSetup() == null ? null : c.getExamSetup().getName())
                .academicYearId(ayId)
                .academicYearName(ayName)
                .termId(termId)
                .isCurrentYear(isCurrent)
                .mode(c.getGenerationMode())
                .templateName(c.getTemplateName())
                .totalMarks(c.getTotalMarks())
                .maxMarks(c.getMaxMarks())
                .percentage(c.getPercentage())
                .grade(c.getGrade())
                .division(c.getDivision())
                .status(c.getStatus())
                .fileUrl("/api/v1/student/exams/results/" + c.getId() + "/pdf")
                .teacherRemarks(c.getTeacherRemarks())
                .subjects(c.getSubjectSnapshot() == null ? List.of() : c.getSubjectSnapshot())
                .build();
    }
}
