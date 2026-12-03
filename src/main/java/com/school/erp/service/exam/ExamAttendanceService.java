package com.school.erp.service.exam;

import com.school.erp.dto.exam.BulkExamAttendanceRequest;
import com.school.erp.dto.exam.ExamAttendanceItemResponse;
import com.school.erp.dto.exam.ExamAttendanceRecordRequest;
import com.school.erp.dto.exam.ExamSessionSummaryResponse;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.exam.ExamAttendance;
import com.school.erp.entity.exam.ExamSchedule;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.exam.ExamTerm;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.exam.ExamAttendanceRepository;
import com.school.erp.repository.exam.ExamScheduleRepository;
import com.school.erp.repository.exam.ExamSetupRepository;
import com.school.erp.repository.exam.ExamTermRepository;
import com.school.erp.security.AuthContextService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExamAttendanceService {

    private final AuthContextService authContextService;
    private final ExamAttendanceRepository examAttendanceRepository;
    private final ExamScheduleRepository examScheduleRepository;
    private final ExamTermRepository examTermRepository;
    private final ExamSetupRepository examSetupRepository;
    private final SchoolRepository schoolRepository;
    private final SchoolClassRepository schoolClassRepository;
    private final SectionRepository sectionRepository;
    private final StudentRepository studentRepository;

    @Transactional
    public Page<ExamAttendanceItemResponse> filterAttendance(
            Long rawSchoolId,
            Long termId,
            Long classId,
            Long sectionId,
            Long examSetupId,
            Long subjectId,
            String status,
            String search,
            Pageable pageable) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        Long effectiveTermId = termId;
        if (effectiveTermId == null && examSetupId != null) {
            effectiveTermId = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                    .map(setup -> setup.getTerm() != null ? setup.getTerm().getId() : null)
                    .orElse(null);
        }

        if (effectiveTermId != null && classId != null) {
            syncAttendanceRoster(schoolId, effectiveTermId, classId, sectionId, examSetupId, subjectId);
        }

        Page<ExamAttendance> page = examAttendanceRepository.filterAttendance(
                schoolId, effectiveTermId, classId, sectionId, examSetupId, subjectId, status, search, pageable);

        return page.map(this::mapToResponse);
    }

    @Transactional(readOnly = true)
    public ExamSessionSummaryResponse getSessionSummary(
            Long rawSchoolId, Long termId, Long examSetupId, Long classId, Long sectionId, Long subjectId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        Long effectiveTermId = termId;
        if (effectiveTermId == null && examSetupId != null) {
            effectiveTermId = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                    .map(setup -> setup.getTerm() != null ? setup.getTerm().getId() : null)
                    .orElse(null);
        }

        long present = examAttendanceRepository.countPresent(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
        long absent = examAttendanceRepository.countAbsent(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
        long leave = examAttendanceRepository.countLeave(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
        long total = examAttendanceRepository.countTotal(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);

        String room = "Not Scheduled";
        String upcoming = "No Upcoming Exams";
        String examDate = null;
        String examStartTime = null;
        
        List<ExamSchedule> schedules = examScheduleRepository.findSchedulesForAttendanceSummary(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
        if (!schedules.isEmpty()) {
            ExamSchedule latest = schedules.get(0);
            room = latest.getRoomNumber() != null ? latest.getRoomNumber() : "TBA";
            upcoming = latest.getSubject().getName() + " (" + latest.getExamDate().toString() + " " + latest.getStartTime().toString() + ")";
            examDate = latest.getExamDate().toString();
            examStartTime = latest.getStartTime().toString();
        }

        return ExamSessionSummaryResponse.builder()
                .roomNumber(room)
                .sessionStatus(schedules.isEmpty() ? "No Schedule" : "Active: " + room)
                .presentCount(present)
                .absentCount(absent)
                .leaveCount(leave)
                .totalExaminees(total)
                .hallCapacity(40)
                .upcomingExam(upcoming)
                .examDate(examDate)
                .examStartTime(examStartTime)
                .build();
    }

    @Transactional
    public ExamAttendanceItemResponse recordAttendance(Long rawSchoolId, ExamAttendanceRecordRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));

        Student student = studentRepository.findById(request.getStudentId())
                .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + request.getStudentId()));

        Long termId = request.getTermId();
        if (termId == null) {
            ExamTerm term = examTermRepository.findFirstBySchoolIdOrderByStartDateDesc(schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("No exam term found for school"));
            termId = term.getId();
        }

        final Long resolvedTermId = termId;
        ExamTerm examTerm = examTermRepository.findByIdAndSchoolId(resolvedTermId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam term not found with id: " + resolvedTermId));

        ExamAttendance attendance = examAttendanceRepository
                .findBySchoolIdAndTermIdAndStudentId(schoolId, resolvedTermId, student.getId())
                .orElseGet(() -> {
                    ExamAttendance a = new ExamAttendance();
                    a.setSchool(school);
                    a.setTerm(examTerm);
                    a.setStudent(student);
                    a.setSchoolClass(student.getSchoolClass());
                    if (student.getSectionId() != null) {
                        a.setSection(sectionRepository.findById(student.getSectionId()).orElse(null));
                    }
                    return a;
                });

        if (request.getExamSetupId() != null) {
            examSetupRepository.findByIdAndSchoolId(request.getExamSetupId(), schoolId)
                    .ifPresent(attendance::setExamSetup);
        }

        if (request.getSeatAssignment() != null && !request.getSeatAssignment().isBlank()) {
            attendance.setSeatAssignment(request.getSeatAssignment());
        }
        if (request.getAttendanceStatus() != null && !request.getAttendanceStatus().isBlank()) {
            attendance.setAttendanceStatus(request.getAttendanceStatus().toUpperCase());
        }
        if (request.getRoomNumber() != null && !request.getRoomNumber().isBlank()) {
            attendance.setRoomNumber(request.getRoomNumber());
        }
        if (request.getRemarks() != null) {
            attendance.setRemarks(request.getRemarks());
        }

        ExamAttendance saved = examAttendanceRepository.save(attendance);
        return mapToResponse(saved);
    }

    @Transactional
    public List<ExamAttendanceItemResponse> recordBulkAttendance(
            Long rawSchoolId, BulkExamAttendanceRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamAttendanceItemResponse> responses = new ArrayList<>();
        for (ExamAttendanceRecordRequest record : request.getRecords()) {
            responses.add(recordAttendance(schoolId, record));
        }
        return responses;
    }

    private void syncAttendanceRoster(
            Long schoolId, Long termId, Long classId, Long sectionId, Long examSetupId, Long subjectId) {
        ExamTerm term = examTermRepository.findByIdAndSchoolId(termId, schoolId).orElse(null);
        if (term == null) return;

        List<Student> students = (sectionId != null)
                ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, classId, sectionId)
                : studentRepository.findBySchoolIdAndSchoolClassId(schoolId, classId);

        if (students.isEmpty()) return;

        ExamSetup setup = (examSetupId != null)
                ? examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId).orElse(null)
                : null;

        List<ExamSchedule> schedules = examScheduleRepository.findSchedulesForAttendanceSummary(
                schoolId, termId, examSetupId, classId, sectionId, subjectId);
        ExamSchedule targetSchedule = schedules.isEmpty() ? null : schedules.get(0);
        if (targetSchedule == null) return;

        List<Long> studentIds = students.stream().map(Student::getId).toList();
        List<ExamAttendance> existingList = examAttendanceRepository.findBySchoolIdAndTermIdAndExamScheduleIdAndStudentIdIn(
                schoolId, termId, targetSchedule.getId(), studentIds);
        Set<Long> existingStudentIds = existingList.stream()
                .map(a -> a.getStudent().getId())
                .collect(Collectors.toSet());

        List<ExamAttendance> toCreate = new ArrayList<>();
        Set<Long> sectionIds = students.stream()
                .filter(s -> !existingStudentIds.contains(s.getId()))
                .map(Student::getSectionId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, com.school.erp.entity.academic.Section> sectionMap = new HashMap<>();
        if (!sectionIds.isEmpty()) {
            sectionRepository.findAllById(sectionIds).forEach(sec -> sectionMap.put(sec.getId(), sec));
        }

        int row = 1;
        int seat = 1;
        for (Student student : students) {
            if (!existingStudentIds.contains(student.getId())) {
                ExamAttendance a = new ExamAttendance();
                a.setSchool(term.getSchool());
                a.setTerm(term);
                a.setExamSetup(setup);
                a.setExamSchedule(targetSchedule);
                a.setStudent(student);
                a.setSchoolClass(student.getSchoolClass());
                if (student.getSectionId() != null) {
                    a.setSection(sectionMap.get(student.getSectionId()));
                }
                a.setRoomNumber(targetSchedule.getRoomNumber() != null ? targetSchedule.getRoomNumber() : "Room 402B");
                a.setSeatAssignment("Row " + row + ", Seat " + seat);
                a.setAttendanceStatus("PRESENT");
                a.setSessionStatus("ACTIVE");
                toCreate.add(a);

                seat++;
                if (seat > 5) {
                    seat = 1;
                    row++;
                }
            }
        }

        if (!toCreate.isEmpty()) {
            examAttendanceRepository.saveAll(toCreate);
        }
    }

    private ExamAttendanceItemResponse mapToResponse(ExamAttendance a) {
        Student s = a.getStudent();
        String studentName = (s != null) ? s.getName() : "Unknown";
        String initials = getInitials(studentName);
        String rollNo = (s != null && s.getRollNumber() != null) ? s.getRollNumber() : "001";
        String studentIdCode = (s != null && s.getAdmissionNo() != null) ? s.getAdmissionNo() : "STU-2024-001";

        return ExamAttendanceItemResponse.builder()
                .id(a.getId())
                .studentId(s != null ? s.getId() : null)
                .studentName(studentName)
                .rollNo(rollNo)
                .studentIdCode(studentIdCode)
                .seatAssignment(a.getSeatAssignment())
                .attendanceStatus(a.getAttendanceStatus())
                .initials(initials)
                .roomNumber(a.getRoomNumber())
                .sessionStatus(a.getSessionStatus())
                .remarks(a.getRemarks())
                .build();
    }

    private String getInitials(String name) {
        if (name == null || name.isBlank()) return "ST";
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
        }
        return ("" + parts[0].charAt(0) + parts[parts.length - 1].charAt(0)).toUpperCase();
    }
}
