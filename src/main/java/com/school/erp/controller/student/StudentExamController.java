package com.school.erp.controller.student;

import com.school.erp.api.ApiResponse;
import com.school.erp.api.PaginationMeta;
import com.school.erp.dto.exam.ExamScheduleResponse;
import com.school.erp.dto.exam.AdmitCardPreviewResponse;
import com.school.erp.dto.exam.StudentReportCardResponse;
import com.school.erp.dto.exam.StudentExamAttendanceItemResponse;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.exam.ExamAttendance;
import com.school.erp.entity.exam.ExamSchedule;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentParent;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.exception.UnauthorizedException;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.PermissionRequired;
import com.school.erp.service.exam.ExamScheduleService;
import com.school.erp.service.exam.ExamAdmitCardService;
import com.school.erp.service.exam.ExamReportCardService;
import com.school.erp.dto.exam.EligibleTermExamsResponse;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.exam.ExamTerm;
import com.school.erp.repository.exam.ExamApplicabilityRepository;
import com.school.erp.repository.exam.ExamAttendanceRepository;
import com.school.erp.repository.exam.ExamScheduleRepository;
import com.school.erp.repository.exam.ExamSetupRepository;
import com.school.erp.repository.exam.ExamTermRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import com.school.erp.service.exam.ExamPdfService;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api/v1/student/exams")
@RequiredArgsConstructor
public class StudentExamController {

    private final AuthContextService authContextService;
    private final StudentRepository studentRepository;
    private final StudentParentRepository studentParentRepository;
    private final ExamScheduleService examScheduleService;
    private final ExamAdmitCardService examAdmitCardService;
    private final ExamReportCardService examReportCardService;
    private final ExamTermRepository examTermRepository;
    private final ExamSetupRepository examSetupRepository;
    private final ExamApplicabilityRepository examApplicabilityRepository;
    private final ExamAttendanceRepository examAttendanceRepository;
    private final ExamScheduleRepository examScheduleRepository;
    private final ExamPdfService examPdfService;

    private Student resolveTargetStudent(AuthenticatedUser user, Long requestedStudentId) {
        if (user.role() == UserRole.PARENT) {
            List<StudentParent> relations = studentParentRepository.findByIdParentUserId(user.userId());
            if (relations.isEmpty()) {
                throw new ResourceNotFoundException("No children linked to parent profile");
            }
            if (requestedStudentId != null) {
                return relations.stream()
                        .filter(sp -> sp.getStudent().getId().equals(requestedStudentId))
                        .map(StudentParent::getStudent)
                        .findFirst()
                        .orElseThrow(() -> new UnauthorizedException("You do not have access to this student's records"));
            }
            return relations.get(0).getStudent();
        }

        if (user.role() == UserRole.STUDENT) {
            List<Student> students = studentRepository.findByUserId(user.userId());
            if (students.isEmpty()) {
                throw new ResourceNotFoundException("Student record not found for the logged-in user");
            }
            Student student = students.stream()
                    .filter(candidate -> user.schoolId() == null || candidate.getSchool() != null
                            && user.schoolId().equals(candidate.getSchool().getId()))
                    .findFirst().orElseThrow(() -> new ResourceNotFoundException("Student record not found"));
            if (requestedStudentId != null && !requestedStudentId.equals(student.getId())
                    && !requestedStudentId.equals(user.userId())) {
                throw new UnauthorizedException("You do not have access to this student's records");
            }
            return student;
        }

        if (requestedStudentId == null || user.schoolId() == null) {
            throw new UnauthorizedException("Select a school and student to view exam records");
        }
        return studentRepository.findByIdAndSchoolId(requestedStudentId, user.schoolId())
                .orElseThrow(() -> new ResourceNotFoundException("Student not found in the selected school"));
    }

    @GetMapping("/timetable")
    @PermissionRequired({
            "student.exams.timetable.view",
            "academics.class_timetable.view",
            "exams_results.exam_schedule_student.view"
    })
    public ResponseEntity<ApiResponse<List<ExamScheduleResponse>>> getTimetable(
            @RequestParam(required = false) Long examSetupId,
            @RequestParam(required = false) Long studentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {

        AuthenticatedUser currentUser = authContextService.requireCurrentUser();
        Student student = resolveTargetStudent(currentUser, studentId);
        Long schoolId = student.getSchool() != null ? student.getSchool().getId() : authContextService.resolveSchoolId(null);

        Long classId = student.getSchoolClass() != null ? student.getSchoolClass().getId() : null;
        Long sectionId = student.getSectionId();

        Page<ExamScheduleResponse> result = examScheduleService.filterSchedules(
                schoolId, examSetupId, classId, sectionId, null, PageRequest.of(page, size));

        return ResponseEntity.ok(ApiResponse.success(
                result.getContent(),
                "Exam timetable retrieved successfully",
                new PaginationMeta(result.getNumber(), result.getSize(), result.getTotalElements())));
    }

    @GetMapping("/admit-card")
    @PermissionRequired({"student.exams.admit_card.view", "exams_results.exam_schedule_student.view"})
    public ResponseEntity<ApiResponse<AdmitCardPreviewResponse>> getAdmitCard(
            @RequestParam(required = false) Long examSetupId,
            @RequestParam(required = false) Long studentId) {

        AuthenticatedUser currentUser = authContextService.requireCurrentUser();
        Student student = resolveTargetStudent(currentUser, studentId);
        Long schoolId = student.getSchool() != null ? student.getSchool().getId() : authContextService.resolveSchoolId(null);

        Long resolvedExamSetupId = examSetupId != null
                ? examSetupId
                : examAdmitCardService.resolveDefaultExamSetupId(schoolId, student);

        boolean feesPaid = examAdmitCardService.isStudentFeesPaidForExam(schoolId, student.getId(), resolvedExamSetupId);
        if (feesPaid) {
            examAdmitCardService.autoGenerateForStudentIfFeesPaid(schoolId, student.getId());
        }

        AdmitCardPreviewResponse preview = examAdmitCardService.getPreview(schoolId, resolvedExamSetupId, student.getId());
        boolean issued = feesPaid && ("GENERATED".equals(preview.getStatus()) || "RELEASED".equals(preview.getStatus()));
        if (!issued) {
            preview.setStatus("PENDING");
            preview.setCardNumber(null);
            preview.setSchedule(List.of());
        }
        return ResponseEntity.ok(ApiResponse.success(
                preview,
                issued ? "Admit card retrieved successfully"
                        : "Admit card will be automatically available once fees due before the exam date are paid"));
    }

    @GetMapping("/eligible-exams")
    @PermissionRequired({
            "student.exams.timetable.view",
            "exams_results.student_exams.view_timetable",
            "student.exams.admit_card.view",
            "student.exams.attendance.view",
            "student.exams.results.view",
            "exams_results.exam_schedule_student.view"
    })
    public ResponseEntity<ApiResponse<List<EligibleTermExamsResponse>>> getEligibleExams(
            @RequestParam(required = false) Long studentId) {

        AuthenticatedUser currentUser = authContextService.requireCurrentUser();
        Student student = resolveTargetStudent(currentUser, studentId);
        Long schoolId = student.getSchool() != null ? student.getSchool().getId() : authContextService.resolveSchoolId(null);

        Long classId = student.getSchoolClass() != null ? student.getSchoolClass().getId() : null;
        Long sectionId = student.getSectionId();

        List<ExamTerm> terms = examTermRepository.findBySchoolIdOrderByStartDateDesc(schoolId);
        List<EligibleTermExamsResponse> result = new ArrayList<>();

        for (ExamTerm term : terms) {
            List<ExamSetup> setups = examSetupRepository.findBySchoolIdAndTermIdOrderByOrderNoAsc(schoolId, term.getId());
            List<EligibleTermExamsResponse.EligibleExamOption> eligibleExams = new ArrayList<>();

            for (ExamSetup setup : setups) {
                boolean isEligible = false;

                if (classId != null) {
                    List<com.school.erp.entity.exam.ExamApplicability> applicabilities =
                            examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, setup.getId());
                    if (!applicabilities.isEmpty()) {
                        isEligible = applicabilities.stream()
                                .anyMatch(app -> app.getSchoolClass().getId().equals(classId)
                                        && (app.getSection() == null || app.getSection().getId().equals(sectionId)));
                    } else {
                        // Fallback: when an exam was scheduled directly without scope blueprint rows,
                        // consider the student eligible if papers are scheduled for their class/section.
                        List<ExamSchedule> classSchedules = examScheduleRepository
                                .findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(
                                        schoolId, setup.getId(), classId);
                        isEligible = classSchedules.stream()
                                .anyMatch(sc -> sc.getSection() == null
                                        || sectionId == null
                                        || sc.getSection().getId().equals(sectionId));
                    }
                }

                if (isEligible) {
                    eligibleExams.add(EligibleTermExamsResponse.EligibleExamOption.builder()
                            .id(setup.getId())
                            .name(setup.getName())
                            .groupName(setup.getGroupName())
                            .evaluationType(setup.getEvaluationType())
                            .status(setup.getStatus())
                            .orderNo(setup.getOrderNo())
                            .build());
                }
            }

            boolean isCurrent = "ACTIVE".equalsIgnoreCase(term.getStatus())
                    || (term.getStartDate() != null && term.getEndDate() != null
                    && !java.time.LocalDate.now().isBefore(term.getStartDate())
                    && !java.time.LocalDate.now().isAfter(term.getEndDate()));

            if (!eligibleExams.isEmpty()) {
                result.add(EligibleTermExamsResponse.builder()
                        .termId(term.getId())
                        .termName(term.getName())
                        .startDate(term.getStartDate())
                        .endDate(term.getEndDate())
                        .isCurrent(isCurrent)
                        .exams(eligibleExams)
                        .build());
            }
        }

        return ResponseEntity.ok(ApiResponse.success(result, "Eligible terms and examinations retrieved successfully"));
    }

    @GetMapping("/attendance")
    @PermissionRequired({
            "student.exams.attendance.view",
            "student.exams.timetable.view",
            "exams_results.exam_attendance.view"
    })
    public ResponseEntity<ApiResponse<List<StudentExamAttendanceItemResponse>>> getExamAttendance(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long termId,
            @RequestParam(required = false) Long examSetupId) {

        AuthenticatedUser currentUser = authContextService.requireCurrentUser();
        Student student = resolveTargetStudent(currentUser, studentId);
        Long schoolId = student.getSchool() != null
                ? student.getSchool().getId()
                : authContextService.resolveSchoolId(null);

        List<ExamAttendance> records = examAttendanceRepository.findStudentExamAttendance(
                schoolId, student.getId(), termId, examSetupId);

        List<StudentExamAttendanceItemResponse> items = records.stream()
                .map(a -> StudentExamAttendanceItemResponse.builder()
                        .id(a.getId())
                        .studentId(student.getId())
                        .termId(a.getTerm() != null ? a.getTerm().getId() : null)
                        .termName(a.getTerm() != null ? a.getTerm().getName() : null)
                        .examSetupId(a.getExamSetup() != null ? a.getExamSetup().getId() : null)
                        .examName(a.getExamSetup() != null ? a.getExamSetup().getName() : null)
                        .examScheduleId(a.getExamSchedule() != null ? a.getExamSchedule().getId() : null)
                        .subjectName(a.getExamSchedule() != null && a.getExamSchedule().getSubject() != null
                                ? a.getExamSchedule().getSubject().getName() : null)
                        .subjectCode(a.getExamSchedule() != null && a.getExamSchedule().getSubject() != null
                                ? a.getExamSchedule().getSubject().getCode() : null)
                        .examDate(a.getExamSchedule() != null ? a.getExamSchedule().getExamDate() : null)
                        .startTime(a.getExamSchedule() != null ? a.getExamSchedule().getStartTime() : null)
                        .endTime(a.getExamSchedule() != null ? a.getExamSchedule().getEndTime() : null)
                        .roomNumber(a.getRoomNumber())
                        .seatAssignment(a.getSeatAssignment())
                        .attendanceStatus(a.getAttendanceStatus())
                        .remarks(a.getRemarks())
                        .build())
                .toList();

        return ResponseEntity.ok(ApiResponse.success(items, "Exam attendance retrieved successfully"));
    }

    @GetMapping("/results")
    @PermissionRequired({"student.exams.results.view", "exams_results.report_card.view", "exams_results.exam_schedule_student.view"})
    public ResponseEntity<ApiResponse<List<StudentReportCardResponse>>> getResults(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long academicYearId,
            @RequestParam(required = false) Long termId,
            @RequestParam(required = false) Long examSetupId) {

        AuthenticatedUser currentUser = authContextService.requireCurrentUser();
        Student student = resolveTargetStudent(currentUser, studentId);
        Long schoolId = student.getSchool() != null ? student.getSchool().getId() : authContextService.resolveSchoolId(null);

        return ResponseEntity.ok(ApiResponse.success(
                examReportCardService.getStudentReportCards(schoolId, student.getId(), academicYearId, termId, examSetupId),
                "Report cards retrieved successfully"));
    }
    @GetMapping("/admit-card/pdf")
    @PermissionRequired({"student.exams.admit_card.view", "exams_results.exam_schedule_student.view"})
    public ResponseEntity<byte[]> downloadAdmitCard(
            @RequestParam(required = false) Long examSetupId,
            @RequestParam(required = false) Long studentId) {
        Student student = resolveTargetStudent(authContextService.requireCurrentUser(), studentId);
        Long schoolId = student.getSchool().getId();
        Long examId = examSetupId != null ? examSetupId
                : examAdmitCardService.resolveDefaultExamSetupId(schoolId, student);
        if (!examAdmitCardService.isStudentFeesPaidForExam(schoolId, student.getId(), examId)) {
            throw new ResourceNotFoundException("Admit card is unavailable while fees due on or before the exam date remain unpaid");
        }
        AdmitCardPreviewResponse card = examAdmitCardService.getPreview(schoolId, examId, student.getId());
        if (!"GENERATED".equals(card.getStatus()) && !"RELEASED".equals(card.getStatus())) {
            throw new ResourceNotFoundException("Admit card has not been generated");
        }
        return pdf("admit-card.pdf", examPdfService.admitCard(card));
    }

    @GetMapping("/results/{cardId}/pdf")
    @PermissionRequired({"student.exams.results.view", "exams_results.report_card.view", "exams_results.exam_schedule_student.view"})
    public ResponseEntity<byte[]> downloadReportCard(@PathVariable Long cardId,
            @RequestParam(required = false) Long studentId) {
        Student student = resolveTargetStudent(authContextService.requireCurrentUser(), studentId);
        StudentReportCardResponse card = examReportCardService
                .getPublishedReportCard(student.getSchool().getId(), student.getId(), cardId);
        return pdf("report-card.pdf", examPdfService.reportCard(card));
    }

    private ResponseEntity<byte[]> pdf(String filename, byte[] data) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
                .body(data);
    }
}
