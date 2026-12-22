package com.school.erp.service.exam;

import com.school.erp.dto.exam.workspace.ExamWorkspaceOverviewResponse;
import com.school.erp.dto.exam.workspace.ExamSubjectConfigDto;
import com.school.erp.dto.exam.workspace.ExamApplicabilityDto;
import com.school.erp.dto.exam.workspace.ExamStudentEligibilityDto;
import com.school.erp.entity.exam.*;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.exam.*;
import com.school.erp.security.AuthContextService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


import com.school.erp.dto.exam.workspace.ExamSubjectBulkAddRequest;
import com.school.erp.dto.exam.workspace.ExamSubjectConfigUpdateRequest;
import com.school.erp.dto.exam.workspace.ExamApplicabilitySyncRequest;
import com.school.erp.entity.academic.ClassSubjectAssignment;
import com.school.erp.entity.academic.Subject;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentSubjectEnrollment;
import com.school.erp.repository.academic.ClassSubjectAssignmentRepository;
import com.school.erp.repository.academic.SubjectRepository;
import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.student.StudentSubjectEnrollmentRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExamWorkspaceService {

    private final AuthContextService authContextService;
    private final ExamSetupRepository examSetupRepository;
    private final ExamSubjectConfigRepository examSubjectConfigRepository;
    private final ExamApplicabilityRepository examApplicabilityRepository;
    private final ExamStudentEligibilityRepository examStudentEligibilityRepository;
    private final ExamScheduleRepository examScheduleRepository;
    private final SubjectRepository subjectRepository;
    private final SchoolClassRepository schoolClassRepository;
    private final SectionRepository sectionRepository;
    private final StudentRepository studentRepository;
    private final ClassSubjectAssignmentRepository classSubjectAssignmentRepository;
    private final StudentSubjectEnrollmentRepository studentSubjectEnrollmentRepository;


    @Transactional(readOnly = true)
    public ExamWorkspaceOverviewResponse getOverview(Long rawSchoolId, Long examSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found"));

        int subjectCount = examSubjectConfigRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId).size();
        int classCount = examApplicabilityRepository.countBySchoolIdAndExamSetupId(schoolId, examSetupId);
        int scheduleCount = examScheduleRepository.countBySchoolIdAndExamSetupId(schoolId, examSetupId);
        int studentCount = (int) examStudentEligibilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId)
                .stream()
                .filter(e -> !"EXEMPTED".equalsIgnoreCase(e.getStatus()))
                .map(e -> e.getStudent().getId())
                .distinct()
                .count();

        return ExamWorkspaceOverviewResponse.builder()
                .id(setup.getId())
                .name(setup.getName())
                .termId(setup.getTerm() != null ? setup.getTerm().getId() : null)
                .termName(setup.getTerm() != null ? setup.getTerm().getName() : null)
                .examType(setup.getGroupName())
                .status(setup.getStatus())
                .evaluationType(setup.getEvaluationType())
                .subjectCount(subjectCount)
                .classCount(classCount)
                .studentCount(studentCount)
                .scheduleCount(scheduleCount)
                .build();
    }

    @Transactional
    public List<ExamSubjectConfigDto> getSubjects(Long rawSchoolId, Long examSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamApplicability> applicabilities = examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
        List<ExamSubjectConfig> configs = examSubjectConfigRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);

        // If classes/sections are already selected but subject configs haven't been synced yet,
        // automatically populate from class_subject_assignments SOT.
        if (configs.isEmpty() && !applicabilities.isEmpty()) {
            ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId).orElse(null);
            if (setup != null) {
                autoSyncSubjectsAndStudentsFromAllotments(schoolId, setup, applicabilities);
                configs = examSubjectConfigRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
            }
        }

        List<ClassSubjectAssignment> allAssignments = classSubjectAssignmentRepository.findBySchoolId(schoolId);

        return configs.stream()
                .map(c -> {
                    Long subId = c.getSubject().getId();
                    List<ClassSubjectAssignment> matchingAssignments = allAssignments.stream()
                            .filter(csa -> csa.getSubject() != null && csa.getSubject().getId().equals(subId))
                            .filter(csa -> applicabilities.isEmpty() || applicabilities.stream().anyMatch(app ->
                                    csa.getSchoolClass() != null &&
                                    csa.getSchoolClass().getId().equals(app.getSchoolClass().getId()) &&
                                    (app.getSection() == null || csa.getSection() == null || csa.getSection().getId().equals(app.getSection().getId()))
                            ))
                            .collect(Collectors.toList());

                    String resolvedType = matchingAssignments.stream()
                            .map(ClassSubjectAssignment::getSubjectType)
                            .filter(t -> t != null && !t.isBlank())
                            .findFirst()
                            .orElse(c.getSubject().getType() != null ? c.getSubject().getType() : "CORE");

                    List<String> assignedClasses = matchingAssignments.stream()
                            .map(csa -> {
                                String clsName = csa.getSchoolClass() != null ? csa.getSchoolClass().getName() : "Class";
                                String secName = csa.getSection() != null ? " (" + csa.getSection().getName() + ")" : "";
                                return clsName + secName;
                            })
                            .distinct()
                            .collect(Collectors.toList());

                    return ExamSubjectConfigDto.builder()
                            .id(c.getId())
                            .subjectId(subId)
                            .subjectName(c.getSubject().getName())
                            .subjectCode(c.getSubject().getCode())
                            .subjectType(resolvedType)
                            .assignedClasses(assignedClasses)
                            .maxMarks(c.getMaxMarks())
                            .passingMarks(c.getPassingMarks())
                            .theoryMarks(c.getTheoryMarks())
                            .practicalMarks(c.getPracticalMarks())
                            .internalMarks(c.getInternalMarks())
                            .build();
                })
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExamApplicabilityDto> getApplicabilities(Long rawSchoolId, Long examSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        return examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId).stream()
                .map(a -> ExamApplicabilityDto.builder()
                        .id(a.getId())
                        .classId(a.getSchoolClass().getId())
                        .className(a.getSchoolClass().getName())
                        .sectionId(a.getSection() != null ? a.getSection().getId() : null)
                        .sectionName(a.getSection() != null ? a.getSection().getName() : "All")
                        .build())
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExamStudentEligibilityDto> getEligibleStudents(Long rawSchoolId, Long examSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamStudentEligibility> allEligibilities = examStudentEligibilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
        
        java.util.Map<Long, List<ExamStudentEligibility>> groupedByStudent = allEligibilities.stream()
                .collect(Collectors.groupingBy(e -> e.getStudent().getId()));
                
        return groupedByStudent.entrySet().stream().map(entry -> {
            Student student = entry.getValue().get(0).getStudent();
            List<com.school.erp.dto.exam.workspace.ExamStudentSubjectEligibilityDto> subjects = entry.getValue().stream()
                .map(e -> com.school.erp.dto.exam.workspace.ExamStudentSubjectEligibilityDto.builder()
                        .eligibilityId(e.getId())
                        .subjectId(e.getExamSubjectConfig().getSubject().getId())
                        .subjectName(e.getExamSubjectConfig().getSubject().getName())
                        .subjectCode(e.getExamSubjectConfig().getSubject().getCode())
                        .status(e.getStatus())
                        .build())
                .collect(Collectors.toList());
                
            boolean allExempted = subjects.stream().allMatch(s -> "EXEMPTED".equals(s.getStatus()));
            String overallStatus = allExempted ? "EXEMPTED" : "ELIGIBLE";
                
            return ExamStudentEligibilityDto.builder()
                    .id(student.getId()) // Using studentId as the ID for the grouped record
                    .studentId(student.getId())
                    .studentName(student.getFirstName() + " " + (student.getLastName() != null ? student.getLastName() : ""))
                    .admissionNo(student.getAdmissionNo())
                    .classId(student.getSchoolClass() != null ? student.getSchoolClass().getId() : null)
                    .className(student.getSchoolClass() != null ? student.getSchoolClass().getName() : "")
                    .sectionId(student.getSectionId())
                    .sectionName(student.getSectionId() != null ? "Section " + student.getSectionId() : "")
                    .status(overallStatus)
                    .remarks(null)
                    .subjects(subjects)
                    .build();
        }).collect(Collectors.toList());
    }

    @Transactional
    public void updateStudentEligibility(Long rawSchoolId, Long examSetupId, Long studentId, com.school.erp.dto.exam.workspace.ExamStudentEligibilityStatusUpdateRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamStudentEligibility> eligibilities = examStudentEligibilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId).stream()
                .filter(e -> e.getStudent().getId().equals(studentId))
                .collect(Collectors.toList());
                
        if (eligibilities.isEmpty()) {
            throw new ResourceNotFoundException("No eligibility records found for student");
        }
        
        for (ExamStudentEligibility e : eligibilities) {
            e.setStatus(request.getStatus());
            examStudentEligibilityRepository.save(e);
        }
    }
    
    @Transactional
    public void updateStudentSubjectEligibility(Long rawSchoolId, Long examSetupId, Long eligibilityId, com.school.erp.dto.exam.workspace.ExamStudentEligibilityStatusUpdateRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamStudentEligibility eligibility = examStudentEligibilityRepository.findById(eligibilityId)
                .orElseThrow(() -> new ResourceNotFoundException("Eligibility record not found"));
        
        if (!eligibility.getSchool().getId().equals(schoolId)
                || !eligibility.getExamSubjectConfig().getExamSetup().getId().equals(examSetupId)) {
            throw new com.school.erp.exception.UnauthorizedException("Unauthorized access to eligibility record");
        }
        
        eligibility.setStatus(request.getStatus());
        examStudentEligibilityRepository.save(eligibility);
    }

    @Transactional
    public void addSubjects(Long rawSchoolId, Long examSetupId, ExamSubjectBulkAddRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found"));

        var subjects = request.getSubjectIds().stream().distinct()
                .map(subjectId -> subjectRepository.findByIdAndSchoolId(subjectId, schoolId)
                        .orElseThrow(() -> new ResourceNotFoundException("Subject not found in this school")))
                .toList();
        var existingIds = examSubjectConfigRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId).stream()
                .map(config -> config.getSubject().getId()).collect(Collectors.toSet());
        for (Subject subject : subjects) {
            if (existingIds.contains(subject.getId())) continue;
            ExamSubjectConfig config = new ExamSubjectConfig();
            config.setSchool(setup.getSchool());
            config.setExamSetup(setup);
            config.setSubject(subject);
            config.setMaxMarks(setup.getDefaultMaxMarks() != null ? setup.getDefaultMaxMarks() : new BigDecimal("100.00"));
            config.setPassingMarks(setup.getDefaultPassingMarks() != null ? setup.getDefaultPassingMarks() : new BigDecimal("35.00"));
            examSubjectConfigRepository.save(config);
        }
    }

    @Transactional
    public void removeSubject(Long rawSchoolId, Long examSetupId, Long configId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSubjectConfig config = examSubjectConfigRepository.findById(configId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject config not found"));
        if (!config.getSchool().getId().equals(schoolId) || !config.getExamSetup().getId().equals(examSetupId)) {
            throw new com.school.erp.exception.UnauthorizedException("Unauthorized access to subject config");
        }
        examSubjectConfigRepository.delete(config);
    }

    @Transactional
    public ExamSubjectConfigDto updateSubjectConfig(Long rawSchoolId, Long examSetupId, Long configId, ExamSubjectConfigUpdateRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSubjectConfig config = examSubjectConfigRepository.findById(configId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject config not found"));
        if (!config.getSchool().getId().equals(schoolId) || !config.getExamSetup().getId().equals(examSetupId)) {
            throw new com.school.erp.exception.UnauthorizedException("Unauthorized access to subject config");
        }
        
        config.setMaxMarks(request.getMaxMarks());
        config.setPassingMarks(request.getPassingMarks());
        config.setTheoryMarks(request.getTheoryMarks());
        config.setPracticalMarks(request.getPracticalMarks());
        config.setInternalMarks(request.getInternalMarks());
        examSubjectConfigRepository.save(config);
        
        return ExamSubjectConfigDto.builder()
                .id(config.getId())
                .subjectId(config.getSubject().getId())
                .subjectName(config.getSubject().getName())
                .subjectCode(config.getSubject().getCode())
                .maxMarks(config.getMaxMarks())
                .passingMarks(config.getPassingMarks())
                .theoryMarks(config.getTheoryMarks())
                .practicalMarks(config.getPracticalMarks())
                .internalMarks(config.getInternalMarks())
                .build();
    }

    @Transactional
    public void syncApplicabilities(Long rawSchoolId, Long examSetupId, ExamApplicabilitySyncRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found"));

        List<ExamApplicability> existing = examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
        List<ExamApplicability> activeApplicabilities = new ArrayList<>();

        // 1. Add or retain requested class/section pairs (batch-loaded classes & sections)
        Set<Long> reqClassIds = request.getApplicabilities().stream()
                .map(ExamApplicabilitySyncRequest.ClassSectionPair::getClassId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> reqSectionIds = request.getApplicabilities().stream()
                .map(ExamApplicabilitySyncRequest.ClassSectionPair::getSectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, SchoolClass> classMap = new HashMap<>();
        if (!reqClassIds.isEmpty()) {
            schoolClassRepository.findAllById(reqClassIds).forEach(sc -> classMap.put(sc.getId(), sc));
        }
        Map<Long, Section> sectionMap = new HashMap<>();
        if (!reqSectionIds.isEmpty()) {
            sectionRepository.findAllById(reqSectionIds).forEach(sec -> sectionMap.put(sec.getId(), sec));
        }

        for (var pair : request.getApplicabilities()) {
            SchoolClass schoolClass = classMap.get(pair.getClassId());
            Section section = sectionMap.get(pair.getSectionId());
            if (schoolClass == null || !schoolId.equals(schoolClass.getSchool().getId())
                    || (pair.getSectionId() != null && (section == null
                    || !schoolId.equals(section.getSchool().getId())
                    || !pair.getClassId().equals(section.getSchoolClass().getId())))) {
                throw new ResourceNotFoundException("Class or section not found in this school");
            }
        }

        for (ExamApplicabilitySyncRequest.ClassSectionPair pair : request.getApplicabilities()) {
            ExamApplicability match = existing.stream().filter(e ->
                e.getSchoolClass().getId().equals(pair.getClassId()) &&
                ((e.getSection() == null && pair.getSectionId() == null) ||
                 (e.getSection() != null && e.getSection().getId().equals(pair.getSectionId())))
            ).findFirst().orElse(null);

            if (match != null) {
                activeApplicabilities.add(match);
            } else {
                SchoolClass schoolClass = pair.getClassId() != null ? classMap.get(pair.getClassId()) : null;
                Section section = pair.getSectionId() != null ? sectionMap.get(pair.getSectionId()) : null;

                if (schoolClass != null) {
                    ExamApplicability newApp = new ExamApplicability();
                    newApp.setSchool(setup.getSchool());
                    newApp.setExamSetup(setup);
                    newApp.setSchoolClass(schoolClass);
                    newApp.setSection(section);
                    ExamApplicability savedApp = examApplicabilityRepository.save(newApp);
                    activeApplicabilities.add(savedApp);
                }
            }
        }

        // 2. Remove deselected class/section pairs and their students' eligibility rows
        List<ExamApplicability> deselected = existing.stream().filter(ext ->
            request.getApplicabilities().stream().noneMatch(pair ->
                ext.getSchoolClass().getId().equals(pair.getClassId()) &&
                ((ext.getSection() == null && pair.getSectionId() == null) ||
                 (ext.getSection() != null && ext.getSection().getId().equals(pair.getSectionId())))
            )
        ).collect(Collectors.toList());

        if (!deselected.isEmpty()) {
            examApplicabilityRepository.deleteAll(deselected);
            List<ExamStudentEligibility> existingEligibilities = examStudentEligibilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
            List<ExamStudentEligibility> eligToDelete = new ArrayList<>();
            for (ExamStudentEligibility ee : existingEligibilities) {
                Student s = ee.getStudent();
                if (s != null && s.getSchoolClass() != null) {
                    boolean matchesDeselected = deselected.stream().anyMatch(ext ->
                            s.getSchoolClass().getId().equals(ext.getSchoolClass().getId()) &&
                            (ext.getSection() == null || (s.getSectionId() != null && s.getSectionId().equals(ext.getSection().getId()))));
                    if (matchesDeselected) {
                        eligToDelete.add(ee);
                    }
                }
            }
            if (!eligToDelete.isEmpty()) {
                examStudentEligibilityRepository.deleteAll(eligToDelete);
            }
        }

        // 3. Automatically discover allotted subjects from class_subject_assignments SOT
        //    and auto-enroll eligible students for the active class/section pairs
        autoSyncSubjectsAndStudentsFromAllotments(schoolId, setup, activeApplicabilities);
    }

    private void autoSyncSubjectsAndStudentsFromAllotments(
            Long schoolId,
            ExamSetup setup,
            List<ExamApplicability> activeApplicabilities
    ) {
        if (activeApplicabilities == null || activeApplicabilities.isEmpty()) {
            return;
        }

        Long examSetupId = setup.getId();
        List<ClassSubjectAssignment> allSchoolAssignments = classSubjectAssignmentRepository.findBySchoolId(schoolId);
        List<ExamSubjectConfig> existingConfigs = new ArrayList<>(
                examSubjectConfigRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId)
        );

        // Map (classId, sectionId) -> list of allotted ClassSubjectAssignment
        Map<ExamApplicability, List<ClassSubjectAssignment>> assignmentsByApp = new LinkedHashMap<>();
        Set<Long> allottedSubjectIds = new LinkedHashSet<>();

        for (ExamApplicability app : activeApplicabilities) {
            Long classId = app.getSchoolClass().getId();
            Long sectionId = app.getSection() != null ? app.getSection().getId() : null;

            List<ClassSubjectAssignment> matched = allSchoolAssignments.stream()
                    .filter(csa -> csa.getStatus() == null || !"INACTIVE".equalsIgnoreCase(csa.getStatus()))
                    .filter(csa -> csa.getSchoolClass() != null && csa.getSchoolClass().getId().equals(classId))
                    .filter(csa -> sectionId == null || csa.getSection() == null || csa.getSection().getId().equals(sectionId))
                    .filter(csa -> csa.getSubject() != null)
                    .collect(Collectors.toList());

            assignmentsByApp.put(app, matched);
            for (ClassSubjectAssignment csa : matched) {
                allottedSubjectIds.add(csa.getSubject().getId());
            }
        }

        // Auto-create ExamSubjectConfig for every allotted subject not yet configured on this exam
        for (Long subjectId : allottedSubjectIds) {
            boolean alreadyConfigured = existingConfigs.stream()
                    .anyMatch(c -> c.getSubject() != null && c.getSubject().getId().equals(subjectId));
            if (!alreadyConfigured) {
                Subject subject = allSchoolAssignments.stream()
                        .map(ClassSubjectAssignment::getSubject)
                        .filter(sub -> sub != null && sub.getId().equals(subjectId))
                        .findFirst()
                        .orElseGet(() -> subjectRepository.findByIdAndSchoolId(subjectId, schoolId).orElse(null));

                if (subject != null) {
                    ExamSubjectConfig config = new ExamSubjectConfig();
                    config.setSchool(setup.getSchool());
                    config.setExamSetup(setup);
                    config.setSubject(subject);
                    config.setMaxMarks(setup.getDefaultMaxMarks() != null ? setup.getDefaultMaxMarks() : new BigDecimal("100.00"));
                    config.setPassingMarks(setup.getDefaultPassingMarks() != null ? setup.getDefaultPassingMarks() : new BigDecimal("35.00"));
                    ExamSubjectConfig savedConfig = examSubjectConfigRepository.save(config);
                    existingConfigs.add(savedConfig);
                }
            }
        }

        // Auto-enroll active students of each applicable class/section into their allotted subjects
        List<ExamStudentEligibility> existingEligibilities = new ArrayList<>(
                examStudentEligibilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId)
        );

        for (ExamApplicability app : activeApplicabilities) {
            Long classId = app.getSchoolClass().getId();
            Long sectionId = app.getSection() != null ? app.getSection().getId() : null;

            List<Student> students = sectionId != null
                    ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, classId, sectionId)
                    : studentRepository.findBySchoolIdAndSchoolClassId(schoolId, classId);

            List<ClassSubjectAssignment> appAssignments = assignmentsByApp.getOrDefault(app, List.of());
            Set<Long> appSubjectIds = appAssignments.stream()
                    .map(csa -> csa.getSubject().getId())
                    .collect(Collectors.toSet());
            Set<Long> electiveSubjectIds = appAssignments.stream()
                    .filter(csa -> "ELECTIVE".equalsIgnoreCase(csa.getSubjectType()))
                    .map(csa -> csa.getSubject().getId())
                    .collect(Collectors.toSet());

            // Fallback: if no class_subject_assignments exist for this class yet, use all existingConfigs
            List<ExamSubjectConfig> targetConfigs = appSubjectIds.isEmpty()
                    ? existingConfigs
                    : existingConfigs.stream()
                            .filter(c -> c.getSubject() != null && appSubjectIds.contains(c.getSubject().getId()))
                            .collect(Collectors.toList());

            Map<Long, List<StudentSubjectEnrollment>> enrollmentsByStudentId = Collections.emptyMap();
            if (!electiveSubjectIds.isEmpty() && !students.isEmpty()) {
                List<Long> studentIds = students.stream().map(Student::getId).collect(Collectors.toList());
                enrollmentsByStudentId = studentSubjectEnrollmentRepository
                        .findBySchoolIdAndStudentIdIn(schoolId, studentIds).stream()
                        .filter(se -> se.getStudent() != null && se.getStudent().getId() != null)
                        .collect(Collectors.groupingBy(se -> se.getStudent().getId()));
            }

            List<ExamStudentEligibility> toSaveEligibilities = new ArrayList<>();
            for (Student s : students) {
                List<StudentSubjectEnrollment> studentEnrollments = enrollmentsByStudentId.getOrDefault(s.getId(), List.of());

                for (ExamSubjectConfig config : targetConfigs) {
                    Long subId = config.getSubject().getId();
                    if (electiveSubjectIds.contains(subId) && !studentEnrollments.isEmpty()) {
                        boolean enrolledInElective = studentEnrollments.stream()
                                .anyMatch(se -> se.getSubject() != null
                                        && se.getSubject().getId().equals(subId)
                                        && !"INACTIVE".equalsIgnoreCase(se.getStatus()));
                        if (!enrolledInElective) {
                            continue;
                        }
                    }

                    boolean alreadyEnrolled = existingEligibilities.stream()
                            .anyMatch(ee -> ee.getStudent().getId().equals(s.getId())
                                    && ee.getExamSubjectConfig().getId().equals(config.getId()));
                    if (!alreadyEnrolled) {
                        ExamStudentEligibility eligibility = new ExamStudentEligibility();
                        eligibility.setSchool(setup.getSchool());
                        eligibility.setExamSubjectConfig(config);
                        eligibility.setStudent(s);
                        eligibility.setStatus("ELIGIBLE");
                        toSaveEligibilities.add(eligibility);
                        existingEligibilities.add(eligibility);
                    }
                }
            }
            if (!toSaveEligibilities.isEmpty()) {
                examStudentEligibilityRepository.saveAll(toSaveEligibilities);
            }
        }
    }

    @Transactional(readOnly = true)
    public List<com.school.erp.dto.exam.ExamScheduleResponse> getExamSchedules(Long rawSchoolId, Long examSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamSchedule> schedules = examScheduleRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
        
        return schedules.stream().map(s -> com.school.erp.dto.exam.ExamScheduleResponse.builder()
            .id(s.getId())
            .schoolId(s.getSchool().getId())
            .examSetupId(s.getExamSetup().getId())
            .classId(s.getSchoolClass().getId())
            .sectionId(s.getSection() != null ? s.getSection().getId() : null)
            .subjectId(s.getSubject().getId())
            .subjectCode(s.getSubject().getCode())
            .subjectName(s.getSubject().getName())
            .examDate(s.getExamDate())
            .startTime(s.getStartTime())
            .endTime(s.getEndTime())
            .roomNumber(s.getRoomNumber())
            .instructions(s.getInstructions())
            .status(s.getStatus())
            .build()
        ).collect(Collectors.toList());
    }

    @Transactional
    public void saveExamSchedules(Long rawSchoolId, Long examSetupId, com.school.erp.dto.exam.BulkExamScheduleRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found"));

        SchoolClass schoolClass = schoolClassRepository.findById(request.getClassId())
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
                
        Section section = request.getSectionId() != null ? sectionRepository.findById(request.getSectionId()).orElse(null) : null;

        // Fetch existing schedules for this class/section and exam setup
        List<ExamSchedule> existingSchedules = examScheduleRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId)
            .stream()
            .filter(s -> s.getSchoolClass().getId().equals(schoolClass.getId()) &&
                         (section == null ? s.getSection() == null : (s.getSection() != null && s.getSection().getId().equals(section.getId()))))
            .collect(Collectors.toList());

        for (com.school.erp.dto.exam.ExamScheduleRequest sr : request.getSchedules()) {
            ExamSchedule schedule = existingSchedules.stream()
                .filter(s -> s.getSubject().getId().equals(sr.getSubjectId()))
                .findFirst()
                .orElse(new ExamSchedule());
                
            if (schedule.getId() == null) {
                schedule.setSchool(setup.getSchool());
                schedule.setExamSetup(setup);
                schedule.setSchoolClass(schoolClass);
                schedule.setSection(section);
                
                Subject subject = subjectRepository.findById(sr.getSubjectId())
                    .orElseThrow(() -> new ResourceNotFoundException("Subject not found"));
                schedule.setSubject(subject);
                
                ExamSubjectConfig config = examSubjectConfigRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId).stream()
                    .filter(c -> c.getSubject().getId().equals(subject.getId()))
                    .findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Exam Subject Config not found for subject: " + subject.getName()));
                schedule.setExamSubjectConfig(config);
            }
            
            schedule.setExamDate(sr.getExamDate());
            schedule.setStartTime(sr.getStartTime());
            schedule.setEndTime(sr.getEndTime());
            schedule.setRoomNumber(sr.getRoomNumber());
            schedule.setInstructions(sr.getInstructions());
            schedule.setStatus(sr.getStatus() != null ? sr.getStatus() : "SCHEDULED");
            
            examScheduleRepository.save(schedule);
        }
    }
}
