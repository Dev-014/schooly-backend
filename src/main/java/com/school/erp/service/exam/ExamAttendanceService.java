package com.school.erp.service.exam;

import com.school.erp.dto.exam.BulkExamAttendanceRequest;
import com.school.erp.dto.exam.ExamAttendanceItemResponse;
import com.school.erp.dto.exam.ExamAttendanceRecordRequest;
import com.school.erp.dto.exam.ExamSessionSummaryResponse;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.exam.ExamAttendance;
import com.school.erp.entity.exam.ExamSchedule;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.exam.ExamTerm;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.exception.BadRequestException;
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
        return filterAttendance(rawSchoolId, termId, classId, sectionId, examSetupId, subjectId, null, status, search, pageable);
    }

    @Transactional
    public Page<ExamAttendanceItemResponse> filterAttendance(
            Long rawSchoolId,
            Long termId,
            Long classId,
            Long sectionId,
            Long examSetupId,
            Long subjectId,
            Long sittingId,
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
            syncAttendanceRoster(schoolId, effectiveTermId, classId, sectionId, examSetupId, subjectId, sittingId);
        }

        Page<ExamAttendance> page = examAttendanceRepository.filterAttendance(
                schoolId, effectiveTermId, classId, sectionId, examSetupId, subjectId, sittingId, status, search, pageable);

        return page.map(this::mapToResponse);
    }

    @Transactional(readOnly = true)
    public ExamSessionSummaryResponse getSessionSummary(
            Long rawSchoolId, Long termId, Long examSetupId, Long classId, Long sectionId, Long subjectId) {
        return getSessionSummary(rawSchoolId, termId, examSetupId, classId, sectionId, subjectId, null);
    }

    @Transactional(readOnly = true)
    public ExamSessionSummaryResponse getSessionSummary(
            Long rawSchoolId, Long termId, Long examSetupId, Long classId, Long sectionId, Long subjectId, Long sittingId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        Long effectiveTermId = termId;
        if (effectiveTermId == null && examSetupId != null) {
            effectiveTermId = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                    .map(setup -> setup.getTerm() != null ? setup.getTerm().getId() : null)
                    .orElse(null);
        }

        List<ExamSchedule> schedules = examScheduleRepository.findSchedulesForAttendanceSummary(
                schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
        long present;
        long absent;
        long leave;
        long total;
        if (sittingId != null) {
            schedules = schedules.stream().filter(sitting -> sittingId.equals(sitting.getId())).toList();
            var counts = schedules.isEmpty() ? Map.<String, Long>of()
                    : examAttendanceRepository.countBySitting(schoolId, sittingId, sectionId).stream()
                            .collect(Collectors.toMap(ExamAttendanceRepository.SittingStatusCount::getStatus,
                                    ExamAttendanceRepository.SittingStatusCount::getAmount));
            present = counts.getOrDefault("PRESENT", 0L);
            absent = counts.getOrDefault("ABSENT", 0L);
            leave = counts.getOrDefault("LEAVE", 0L);
            total = counts.values().stream().mapToLong(Long::longValue).sum();
        } else {
            present = examAttendanceRepository.countPresent(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
            absent = examAttendanceRepository.countAbsent(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
            leave = examAttendanceRepository.countLeave(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
            total = examAttendanceRepository.countTotal(schoolId, effectiveTermId, examSetupId, classId, sectionId, subjectId);
        }

        String room = "Not Scheduled";
        String upcoming = "No Upcoming Exams";
        String examDate = null;
        String examStartTime = null;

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

        return persistAttendance(resolveAttendance(schoolId, request));
    }

    private record AttendanceTarget(ExamAttendanceRecordRequest request, Student student, ExamSchedule schedule) {}

    private AttendanceTarget resolveAttendance(Long schoolId, ExamAttendanceRecordRequest request) {
        Student student = studentRepository.findByIdAndSchoolId(request.getStudentId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found in this school"));
        if (student.getSchoolClass() == null) {
            throw new BadRequestException("Student is not assigned to a class");
        }
        Long classId = student.getSchoolClass().getId();
        Long sectionId = student.getSectionId();
        ExamSchedule schedule;
        if (request.getExamScheduleId() != null) {
            schedule = examScheduleRepository.findByIdAndSchoolId(request.getExamScheduleId(), schoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Exam sitting not found in this school"));
        } else {
            var candidates = examScheduleRepository.findSchedulesForAttendanceSummary(schoolId, request.getTermId(),
                    request.getExamSetupId(), classId, sectionId, request.getSubjectId()).stream()
                    .filter(candidate -> candidate.getSection() == null
                            || candidate.getSection().getId().equals(sectionId)).toList();
            if (candidates.size() != 1) throw new BadRequestException("Select a specific exam sitting");
            schedule = candidates.get(0);
        }
        if (!classId.equals(schedule.getSchoolClass().getId())
                || (schedule.getSection() != null && !schedule.getSection().getId().equals(sectionId))
                || (request.getClassId() != null && !request.getClassId().equals(classId))
                || (request.getSectionId() != null && !request.getSectionId().equals(sectionId))
                || (request.getExamSetupId() != null && !request.getExamSetupId().equals(schedule.getExamSetup().getId()))
                || (request.getTermId() != null && !request.getTermId().equals(schedule.getExamSetup().getTerm().getId()))
                || (request.getSubjectId() != null && !request.getSubjectId().equals(schedule.getSubject().getId()))) {
            throw new BadRequestException("The selected sitting does not match this student or exam");
        }
        if (!List.of("PRESENT", "ABSENT", "LEAVE").contains(request.getAttendanceStatus().toUpperCase(java.util.Locale.ROOT))) {
            throw new BadRequestException("Invalid attendance status");
        }
        return new AttendanceTarget(request, student, schedule);
    }

    private ExamAttendanceItemResponse persistAttendance(AttendanceTarget target) {
        var request = target.request();
        var student = target.student();
        var schedule = target.schedule();
        Long schoolId = schedule.getSchool().getId();
        examScheduleRepository.lockSitting(schoolId, schedule.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Exam sitting not found in this school"));
        var term = schedule.getExamSetup().getTerm();
        ExamAttendance attendance = examAttendanceRepository
                .findBySchoolIdAndTermIdAndStudentIdAndExamScheduleId(schoolId, term.getId(), student.getId(), schedule.getId())
                .orElseGet(() -> {
                    ExamAttendance a = new ExamAttendance();
                    a.setSchool(schedule.getSchool());
                    a.setTerm(term);
                    a.setExamSetup(schedule.getExamSetup());
                    a.setExamSchedule(schedule);
                    a.setStudent(student);
                    a.setSchoolClass(student.getSchoolClass());
                    a.setRoomNumber(schedule.getRoomNumber());
                    if (student.getSectionId() != null) {
                        a.setSection(sectionRepository.findByIdAndSchoolId(student.getSectionId(), schoolId).orElse(null));
                    }
                    return a;
                });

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
        var targets = request.getRecords().stream().map(record -> resolveAttendance(schoolId, record))
                .sorted(java.util.Comparator.comparing(target -> target.schedule().getId())).toList();
        targets.forEach(target -> responses.add(persistAttendance(target)));
        return responses;
    }

    private void syncAttendanceRoster(
            Long schoolId, Long termId, Long classId, Long sectionId, Long examSetupId, Long subjectId, Long sittingId) {
        ExamTerm term = examTermRepository.findByIdAndSchoolId(termId, schoolId).orElse(null);
        if (term == null) return;

        List<Student> students = (sectionId != null)
                ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, classId, sectionId)
                : studentRepository.findBySchoolIdAndSchoolClassId(schoolId, classId);

        if (students.isEmpty()) return;

        List<ExamSchedule> schedules = examScheduleRepository.findSchedulesForAttendanceSummary(
                schoolId, termId, examSetupId, classId, sectionId, subjectId);
        ExamSchedule targetSchedule = sittingId == null
                ? (schedules.size() == 1 ? schedules.get(0) : null)
                : schedules.stream().filter(sitting -> sittingId.equals(sitting.getId())).findFirst().orElse(null);
        if (targetSchedule == null || examScheduleRepository.lockSitting(schoolId, targetSchedule.getId()).isEmpty()) return;

        if (targetSchedule.getSection() != null) {
            students = students.stream()
                    .filter(student -> targetSchedule.getSection().getId().equals(student.getSectionId())).toList();
        }
        if (students.isEmpty()) return;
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
            sectionRepository.findAllById(sectionIds).stream()
                    .filter(sec -> schoolId.equals(sec.getSchool().getId()))
                    .forEach(sec -> sectionMap.put(sec.getId(), sec));
        }

        int row = 1;
        int seat = 1;
        for (Student student : students) {
            if (!existingStudentIds.contains(student.getId())) {
                ExamAttendance a = new ExamAttendance();
                a.setSchool(term.getSchool());
                a.setTerm(term);
                a.setExamSetup(targetSchedule.getExamSetup());
                a.setExamSchedule(targetSchedule);
                a.setStudent(student);
                a.setSchoolClass(student.getSchoolClass());
                if (student.getSectionId() != null) {
                    a.setSection(sectionMap.get(student.getSectionId()));
                }
                a.setRoomNumber(targetSchedule.getRoomNumber());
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
                .examScheduleId(a.getExamSchedule() != null ? a.getExamSchedule().getId() : null)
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
