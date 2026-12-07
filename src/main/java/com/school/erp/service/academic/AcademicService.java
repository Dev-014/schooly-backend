package com.school.erp.service.academic;

import com.school.erp.dto.academic.*;
import com.school.erp.entity.academic.*;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserAssignment;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentSubjectEnrollment;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.academic.*;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.student.StudentSubjectEnrollmentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.service.superadmin.EntitlementService;
import com.school.erp.security.AuthContextService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class AcademicService {

    private final AcademicYearRepository academicYearRepository;
    private final SectionRepository sectionRepository;
    private final SubjectRepository subjectRepository;
    private final TimetablePeriodRepository periodRepository;
    private final SchoolRepository schoolRepository;
    private final SchoolClassRepository classRepository;
    private final AuthContextService authContextService;
    private final EntitlementService entitlementService;
    private final ClassTeacherAssignmentRepository assignmentRepository;
    private final StaffRepository staffRepository;
    private final com.school.erp.repository.auth.UserRepository userRepository;
    private final ClassSubjectAssignmentRepository classSubjectAssignmentRepository;
    private final StudentSubjectEnrollmentRepository studentSubjectEnrollmentRepository;
    private final StudentRepository studentRepository;
    private final TimetableEntryRepository timetableEntryRepository;
    private final com.school.erp.repository.auth.UserAssignmentRepository userAssignmentRepository;

    public AcademicService(
            AcademicYearRepository academicYearRepository,
            SectionRepository sectionRepository,
            SubjectRepository subjectRepository,
            TimetablePeriodRepository periodRepository,
            SchoolRepository schoolRepository,
            SchoolClassRepository classRepository,
            AuthContextService authContextService,
            EntitlementService entitlementService,
            ClassTeacherAssignmentRepository assignmentRepository,
            StaffRepository staffRepository,
            com.school.erp.repository.auth.UserRepository userRepository,
            ClassSubjectAssignmentRepository classSubjectAssignmentRepository,
            StudentSubjectEnrollmentRepository studentSubjectEnrollmentRepository,
            StudentRepository studentRepository,
            TimetableEntryRepository timetableEntryRepository,
            com.school.erp.repository.auth.UserAssignmentRepository userAssignmentRepository
    ) {
        this.academicYearRepository = academicYearRepository;
        this.sectionRepository = sectionRepository;
        this.subjectRepository = subjectRepository;
        this.periodRepository = periodRepository;
        this.schoolRepository = schoolRepository;
        this.classRepository = classRepository;
        this.authContextService = authContextService;
        this.entitlementService = entitlementService;
        this.assignmentRepository = assignmentRepository;
        this.staffRepository = staffRepository;
        this.userRepository = userRepository;
        this.classSubjectAssignmentRepository = classSubjectAssignmentRepository;
        this.studentSubjectEnrollmentRepository = studentSubjectEnrollmentRepository;
        this.studentRepository = studentRepository;
        this.timetableEntryRepository = timetableEntryRepository;
        this.userAssignmentRepository = userAssignmentRepository;
    }

    // --- Academic Years ---
    public List<AcademicYearResponse> getAcademicYears(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        return academicYearRepository.findBySchoolId(effectiveSchoolId).stream()
                .map(this::toYearResponse)
                .toList();
    }

    public List<AcademicYearResponse> searchAcademicYears(Long schoolId, String search) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        String term = search.strip();
        return academicYearRepository.findBySchoolIdAndNameContainingIgnoreCaseOrSchoolIdAndDisplayNameContainingIgnoreCase(effectiveSchoolId, term, effectiveSchoolId, term)
                .stream().map(this::toYearResponse).toList();
    }

    @Transactional
    public AcademicYearResponse createAcademicYear(AcademicYearRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);
        if (request.startDate() != null && request.endDate() != null && request.endDate().isBefore(request.startDate())) {
            throw new com.school.erp.exception.BadRequestException("End date must be on or after start date");
        }

        School school = getSchool(effectiveSchoolId);
        AcademicYear year = new AcademicYear();
        year.setSchool(school);
        year.setName(request.name());
        year.setDisplayName(request.displayName());
        year.setStartDate(request.startDate());
        year.setEndDate(request.endDate());
        year.setStatus(request.status() != null ? request.status() : "ACTIVE");
        return toYearResponse(academicYearRepository.save(year));
    }

    @Transactional
    public AcademicYearResponse activateAcademicYear(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        // Deactivate existing years and activate requested
        List<AcademicYear> all = academicYearRepository.findBySchoolId(effectiveSchoolId);
        for (AcademicYear ay : all) {
            if (ay.getId().equals(id)) {
                ay.setStatus("ACTIVE");
            } else if ("ACTIVE".equalsIgnoreCase(ay.getStatus())) {
                ay.setStatus("INACTIVE");
            }
        }
        AcademicYear target = academicYearRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));
        return toYearResponse(target);
    }

    @Transactional
    public AcademicYearResponse updateAcademicYear(Long id, Long schoolId, AcademicYearRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId != null ? schoolId : request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        AcademicYear target = academicYearRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));
        java.time.LocalDate start = request.startDate() != null ? request.startDate() : target.getStartDate();
        java.time.LocalDate end = request.endDate() != null ? request.endDate() : target.getEndDate();
        if (start != null && end != null && end.isBefore(start)) throw new com.school.erp.exception.BadRequestException("End date must be on or after start date");
        if (request.name() != null) target.setName(request.name());
        if (request.displayName() != null) target.setDisplayName(request.displayName());
        if (request.startDate() != null) target.setStartDate(request.startDate());
        if (request.endDate() != null) target.setEndDate(request.endDate());
        if (request.status() != null) target.setStatus(request.status());
        return toYearResponse(academicYearRepository.save(target));
    }

    @Transactional
    public void deleteAcademicYear(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        AcademicYear target = academicYearRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));
        academicYearRepository.delete(target);
    }

    // --- Sections ---
    public List<SectionResponse> getSections(Long schoolId, Long classId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        List<Section> list = classId == null
                ? sectionRepository.findBySchoolId(effectiveSchoolId)
                : sectionRepository.findBySchoolIdAndSchoolClassId(effectiveSchoolId, classId);
        return list.stream().map(this::toSectionResponse).toList();
    }

    @Transactional
    public SectionResponse createSection(SectionRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        School school = getSchool(effectiveSchoolId);
        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        Section sec = new Section();
        sec.setSchool(school);
        sec.setSchoolClass(schoolClass);
        sec.setName(request.name());
        sec.setRoomNumber(request.roomNumber());
        sec.setCapacity(request.capacity() != null ? request.capacity() : 40);
        return toSectionResponse(sectionRepository.save(sec));
    }

    @Transactional
    public SectionResponse updateSection(Long id, Long schoolId, SectionRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId != null ? schoolId : request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Section sec = sectionRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Section not found"));
        if (request.classId() != null) {
            SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
            sec.setSchoolClass(schoolClass);
        }
        sec.setName(request.name());
        sec.setRoomNumber(request.roomNumber());
        sec.setCapacity(request.capacity() != null ? request.capacity() : 40);
        return toSectionResponse(sectionRepository.save(sec));
    }

    @Transactional
    public void deleteSection(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Section sec = sectionRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Section not found"));
        sectionRepository.delete(sec);
    }

    // --- Subjects ---
    public List<SubjectResponse> getSubjects(Long schoolId, String gradeLevel) {
        return getSubjects(schoolId, gradeLevel, null);
    }

    public List<SubjectResponse> getSubjects(Long schoolId, String gradeLevel, String search) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        List<Subject> list = search != null && !search.isBlank()
                ? (gradeLevel == null ? subjectRepository.findBySchoolIdAndNameContainingIgnoreCase(effectiveSchoolId, search.strip()) : subjectRepository.findBySchoolIdAndGradeLevelAndNameContainingIgnoreCase(effectiveSchoolId, gradeLevel, search.strip()))
                : gradeLevel == null
                ? subjectRepository.findBySchoolId(effectiveSchoolId)
                : subjectRepository.findBySchoolIdAndGradeLevel(effectiveSchoolId, gradeLevel);
        return list.stream().map(this::toSubjectResponse).toList();
    }

    @Transactional
    public SubjectResponse createSubject(SubjectRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        if (request.name() != null && subjectRepository
                .findBySchoolIdAndNameIgnoreCase(effectiveSchoolId, request.name().strip()).isPresent()) {
            throw new com.school.erp.exception.ConflictException("A subject with this name already exists in this school.");
        }
        School school = getSchool(effectiveSchoolId);
        Subject sub = new Subject();
        sub.setSchool(school);
        sub.setCode(generateSubjectCode(request.name(), effectiveSchoolId));
        sub.setName(request.name());
        sub.setType(request.type() != null ? request.type() : "THEORY");
        sub.setCredits(request.credits() != null ? request.credits() : 3);
        sub.setGradeLevel(request.gradeLevel());
        sub.setStatus("ACTIVE");
        return toSubjectResponse(subjectRepository.save(sub));
    }

    @Transactional
    public SubjectResponse updateSubject(Long id, Long schoolId, SubjectRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId != null ? schoolId : request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Subject sub = subjectRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject not found"));
        // Code is never overwritten on update — it was auto-generated at creation
        sub.setName(request.name());
        sub.setType(request.type() != null ? request.type() : "THEORY");
        sub.setCredits(request.credits() != null ? request.credits() : 3);
        sub.setGradeLevel(request.gradeLevel());
        return toSubjectResponse(subjectRepository.save(sub));
    }

    @Transactional
    public void deleteSubject(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Subject sub = subjectRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject not found"));
        subjectRepository.delete(sub);
    }

    // --- Timetable Periods ---
    public List<TimetablePeriodResponse> getTimetablePeriods(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        return periodRepository.findBySchoolIdOrderByPeriodNumberAsc(effectiveSchoolId).stream()
                .map(this::toPeriodResponse)
                .toList();
    }

    @Transactional
    public TimetablePeriodResponse createTimetablePeriod(TimetablePeriodRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        School school = getSchool(effectiveSchoolId);
        TimetablePeriod p = new TimetablePeriod();
        p.setSchool(school);
        p.setPeriodNumber(request.periodNumber());
        p.setName(request.name());
        p.setStartTime(request.startTime());
        p.setEndTime(request.endTime());
        p.setIsBreak(request.isBreak() != null && request.isBreak());
        return toPeriodResponse(periodRepository.save(p));
    }

    @Transactional
    public TimetablePeriodResponse updateTimetablePeriod(Long id, Long schoolId, TimetablePeriodRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId != null ? schoolId : request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        TimetablePeriod p = periodRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Timetable period not found"));
        if (request.periodNumber() != null) p.setPeriodNumber(request.periodNumber());
        if (request.name() != null) p.setName(request.name());
        if (request.startTime() != null) p.setStartTime(request.startTime());
        if (request.endTime() != null) p.setEndTime(request.endTime());
        if (request.isBreak() != null) p.setIsBreak(request.isBreak());
        return toPeriodResponse(periodRepository.save(p));
    }

    @Transactional
    public void deleteTimetablePeriod(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        TimetablePeriod p = periodRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Timetable period not found"));
        timetableEntryRepository.deleteBySchoolIdAndPeriodId(effectiveSchoolId, id);
        periodRepository.delete(p);
    }

    // --- Class Teacher Assignments ---
    public List<ClassTeacherAssignmentResponse> getClassTeacherAssignments(Long schoolId, Long academicYearId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        
        List<ClassTeacherAssignment> list;
        if (academicYearId != null) {
            list = assignmentRepository.findBySchoolIdAndAcademicYearId(effectiveSchoolId, academicYearId);
        } else {
            // Find active year
            AcademicYear activeYear = academicYearRepository.findBySchoolId(effectiveSchoolId).stream()
                    .filter(y -> "ACTIVE".equals(y.getStatus()))
                    .findFirst()
                    .orElse(null);
            if (activeYear != null) {
                list = assignmentRepository.findBySchoolIdAndAcademicYearId(effectiveSchoolId, activeYear.getId());
            } else {
                list = assignmentRepository.findBySchoolIdAndStatus(effectiveSchoolId, "ACTIVE");
            }
        }
        return list.stream().map(this::toAssignmentResponse).toList();
    }

    public List<ClassTeacherAssignmentResponse> getClassTeacherAssignments(Long schoolId, Long academicYearId, Long classId, Long sectionId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        if (academicYearId == null || classId == null) throw new com.school.erp.exception.BadRequestException("Choose an academic session and class");
        var list = sectionId == null
                ? assignmentRepository.findBySchoolIdAndAcademicYearIdAndSchoolClassId(effectiveSchoolId, academicYearId, classId)
                : assignmentRepository.findBySchoolIdAndAcademicYearIdAndSchoolClassIdAndSectionId(effectiveSchoolId, academicYearId, classId, sectionId);
        return list.stream().map(this::toAssignmentResponse).toList();
    }

    public List<ClassTeacherAssignmentResponse> getMyClassTeacherAssignments(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser == null || currentUser.userId() == null) {
            return List.of();
        }

        List<ClassTeacherAssignmentResponse> result = new java.util.ArrayList<>();
        java.util.Set<String> seenKeys = new java.util.HashSet<>();

        // 1. From class_teacher_assignments table
        staffRepository.findByUserId(currentUser.userId()).ifPresent(staff -> {
            List<ClassTeacherAssignment> assignments = assignmentRepository.findBySchoolIdAndStaffIdAndStatus(effectiveSchoolId, staff.getId(), "ACTIVE");
            for (ClassTeacherAssignment a : assignments) {
                String key = a.getSchoolClass().getId() + "_" + (a.getSection() != null ? a.getSection().getId() : "all");
                seenKeys.add(key);
                result.add(toAssignmentResponse(a));
            }
        });

        // 2. From user_assignments table (HR / Staff profile role assignments)
        List<com.school.erp.entity.auth.UserAssignment> userAssignments = userAssignmentRepository.findBySchoolIdAndUserIdAndAssignmentTypeAndIsActiveTrue(
                effectiveSchoolId, currentUser.userId(), "class_teacher");

        if (!userAssignments.isEmpty()) {
            Staff staff = staffRepository.findByUserId(currentUser.userId()).orElse(null);
            String staffName = staff != null ? ((staff.getFirstName() != null ? staff.getFirstName() : "") + " " + (staff.getLastName() != null ? staff.getLastName() : "")).trim() : "Teacher";
            String staffEmail = staff != null ? staff.getEmail() : null;

            java.util.Set<Long> uaClassIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getClassId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
            java.util.Set<Long> uaSectionIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getSectionId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
            java.util.Set<Long> uaYearIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getAcademicSessionId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());

            java.util.Map<Long, SchoolClass> classMap = new java.util.HashMap<>();
            if (!uaClassIds.isEmpty()) classRepository.findAllById(uaClassIds).forEach(c -> classMap.put(c.getId(), c));
            java.util.Map<Long, Section> sectionMap = new java.util.HashMap<>();
            if (!uaSectionIds.isEmpty()) sectionRepository.findAllById(uaSectionIds).forEach(s -> sectionMap.put(s.getId(), s));
            java.util.Map<Long, AcademicYear> yearMap = new java.util.HashMap<>();
            if (!uaYearIds.isEmpty()) academicYearRepository.findAllById(uaYearIds).forEach(y -> yearMap.put(y.getId(), y));

            for (com.school.erp.entity.auth.UserAssignment ua : userAssignments) {
                String key = ua.getClassId() + "_" + (ua.getSectionId() != null ? ua.getSectionId() : "all");
                if (!seenKeys.contains(key)) {
                    seenKeys.add(key);

                    SchoolClass sc = ua.getClassId() != null ? classMap.get(ua.getClassId()) : null;
                    Section sec = ua.getSectionId() != null ? sectionMap.get(ua.getSectionId()) : null;
                    AcademicYear ay = ua.getAcademicSessionId() != null ? yearMap.get(ua.getAcademicSessionId()) : null;

                    result.add(new ClassTeacherAssignmentResponse(
                            ua.getId(),
                            ua.getSchoolId(),
                            staff != null ? staff.getId() : null,
                            staffName,
                            staffEmail,
                            ua.getClassId(),
                            sc != null ? sc.getName() : (ua.getClassId() != null ? "Class " + ua.getClassId() : null),
                            ua.getSectionId(),
                            sec != null ? sec.getName() : null,
                            ua.getAcademicSessionId(),
                            ay != null ? ay.getName() : null,
                            "ACTIVE"
                    ));
                }
            }
        }

        return result;
    }

    public List<ClassSubjectAssignmentResponse> getMySubjectTeacherAssignments(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser == null || currentUser.userId() == null) {
            return List.of();
        }

        List<ClassSubjectAssignmentResponse> result = new java.util.ArrayList<>();
        java.util.Set<String> seenKeys = new java.util.HashSet<>();

        // 1. Primary SOT: Timetable Entries from Academic Master Data
        Staff staff = staffRepository.findBySchoolIdAndUserId(effectiveSchoolId, currentUser.userId())
                .or(() -> staffRepository.findByUserId(currentUser.userId()))
                .orElse(null);

        if (staff != null) {
            List<TimetableEntry> entries = timetableEntryRepository.findBySchoolIdAndTeacherId(effectiveSchoolId, staff.getId());
            for (TimetableEntry te : entries) {
                if (te.getSchoolClass() == null || te.getSubject() == null) {
                    continue;
                }
                Long classId = te.getSchoolClass().getId();
                Long sectionId = te.getSection() != null ? te.getSection().getId() : null;
                Long subjectId = te.getSubject().getId();

                String key = classId + "_" + (sectionId != null ? sectionId : "all") + "_" + subjectId;
                if (!seenKeys.contains(key)) {
                    seenKeys.add(key);

                    result.add(new ClassSubjectAssignmentResponse(
                            te.getId(),
                            te.getSchool() != null ? te.getSchool().getId() : effectiveSchoolId,
                            classId,
                            te.getSchoolClass().getName(),
                            sectionId,
                            te.getSection() != null ? te.getSection().getName() : null,
                            subjectId,
                            te.getSubject().getName(),
                            te.getSubject().getCode(),
                            te.getAcademicYear() != null ? te.getAcademicYear().getId() : null,
                            te.getAcademicYear() != null ? te.getAcademicYear().getName() : null,
                            te.getSubject().getType() != null ? te.getSubject().getType() : "THEORY",
                            te.getStatus() != null ? te.getStatus() : "ACTIVE"
                    ));
                }
            }
        }

        // 2. Secondary / Fallback: user_assignments table
        List<com.school.erp.entity.auth.UserAssignment> userAssignments = userAssignmentRepository.findBySchoolIdAndUserIdAndAssignmentTypeAndIsActiveTrue(
                effectiveSchoolId, currentUser.userId(), "subject_teacher");

        if (!userAssignments.isEmpty()) {
            java.util.Set<Long> uaClassIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getClassId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
            java.util.Set<Long> uaSectionIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getSectionId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
            java.util.Set<Long> uaSubjectIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getSubjectId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
            java.util.Set<Long> uaYearIds = userAssignments.stream().map(com.school.erp.entity.auth.UserAssignment::getAcademicSessionId).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());

            java.util.Map<Long, SchoolClass> classMap = new java.util.HashMap<>();
            if (!uaClassIds.isEmpty()) classRepository.findAllById(uaClassIds).forEach(c -> classMap.put(c.getId(), c));
            java.util.Map<Long, Section> sectionMap = new java.util.HashMap<>();
            if (!uaSectionIds.isEmpty()) sectionRepository.findAllById(uaSectionIds).forEach(s -> sectionMap.put(s.getId(), s));
            java.util.Map<Long, Subject> subjectMap = new java.util.HashMap<>();
            if (!uaSubjectIds.isEmpty()) subjectRepository.findAllById(uaSubjectIds).forEach(sub -> subjectMap.put(sub.getId(), sub));
            java.util.Map<Long, AcademicYear> yearMap = new java.util.HashMap<>();
            if (!uaYearIds.isEmpty()) academicYearRepository.findAllById(uaYearIds).forEach(y -> yearMap.put(y.getId(), y));

            for (com.school.erp.entity.auth.UserAssignment ua : userAssignments) {
                String key = ua.getClassId() + "_" + (ua.getSectionId() != null ? ua.getSectionId() : "all") + "_" + ua.getSubjectId();
                if (!seenKeys.contains(key)) {
                    seenKeys.add(key);

                    SchoolClass sc = ua.getClassId() != null ? classMap.get(ua.getClassId()) : null;
                    Section sec = ua.getSectionId() != null ? sectionMap.get(ua.getSectionId()) : null;
                    Subject sub = ua.getSubjectId() != null ? subjectMap.get(ua.getSubjectId()) : null;
                    AcademicYear ay = ua.getAcademicSessionId() != null ? yearMap.get(ua.getAcademicSessionId()) : null;

                    result.add(new ClassSubjectAssignmentResponse(
                            ua.getId(),
                            ua.getSchoolId(),
                            ua.getClassId(),
                            sc != null ? sc.getName() : (ua.getClassId() != null ? "Class " + ua.getClassId() : null),
                            ua.getSectionId(),
                            sec != null ? sec.getName() : null,
                            ua.getSubjectId(),
                            sub != null ? sub.getName() : (ua.getSubjectId() != null ? "Subject " + ua.getSubjectId() : null),
                            sub != null ? sub.getCode() : null,
                            ua.getAcademicSessionId(),
                            ay != null ? ay.getName() : null,
                            sub != null ? sub.getType() : "THEORY",
                            "ACTIVE"
                    ));
                }
            }
        }

        return result;
    }


    @Transactional
    public ClassTeacherAssignmentResponse assignClassTeacher(ClassTeacherAssignmentRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        School school = getSchool(effectiveSchoolId);
        Staff staff = staffRepository.findByIdAndSchoolId(request.staffId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Staff not found"));
        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        Section section = sectionRepository.findByIdAndSchoolId(request.sectionId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Section not found"));
        if (section.getSchoolClass() == null || !schoolClass.getId().equals(section.getSchoolClass().getId())) {
            throw new com.school.erp.exception.BadRequestException("Section does not belong to the selected class");
        }
        AcademicYear year = academicYearRepository.findByIdAndSchoolId(request.academicYearId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic Year not found"));

        // Enforce policy: deactivate previous active assignment for this section and year
        assignmentRepository.findBySchoolIdAndSectionIdAndAcademicYearIdAndStatus(effectiveSchoolId, section.getId(), year.getId(), "ACTIVE")
                .ifPresent(existing -> {
                    existing.setStatus("INACTIVE");
                    assignmentRepository.saveAndFlush(existing);
                });

        // Also deactivate any previous active assignment for this staff member in this school
        // so that if a teacher is reassigned to another class-section, they are unassigned from their previous class
        List<ClassTeacherAssignment> existingForStaff = assignmentRepository.findBySchoolIdAndStaffIdAndStatus(effectiveSchoolId, staff.getId(), "ACTIVE");
        if (existingForStaff != null) {
            for (ClassTeacherAssignment existingStaffAssignment : existingForStaff) {
                existingStaffAssignment.setStatus("INACTIVE");
                assignmentRepository.saveAndFlush(existingStaffAssignment);
            }
        }

        ClassTeacherAssignment assignment = new ClassTeacherAssignment();
        assignment.setSchool(school);
        assignment.setStaff(staff);
        assignment.setSchoolClass(schoolClass);
        assignment.setSection(section);
        assignment.setAcademicYear(year);
        assignment.setStatus(request.status() != null ? request.status() : "ACTIVE");

        return toAssignmentResponse(assignmentRepository.save(assignment));
    }

    @Transactional
    public ClassTeacherAssignmentResponse updateAssignmentStatus(Long id, Long schoolId, String status) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        ClassTeacherAssignment assignment = assignmentRepository.findByIdAndSchoolId(id, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found"));
        assignment.setStatus(status);
        return toAssignmentResponse(assignmentRepository.save(assignment));
    }

    private School getSchool(Long schoolId) {
        return schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found for id " + schoolId));
    }

    private AcademicYearResponse toYearResponse(AcademicYear ay) {
        return new AcademicYearResponse(ay.getId(), ay.getSchool().getId(), ay.getName(), ay.getDisplayName(), ay.getStartDate(), ay.getEndDate(), ay.getStatus());
    }

    private SectionResponse toSectionResponse(Section sec) {
        return new SectionResponse(sec.getId(), sec.getSchoolClass().getId(), sec.getSchoolClass().getName(), sec.getSchool().getId(), sec.getName(), sec.getRoomNumber(), sec.getCapacity());
    }

    private SubjectResponse toSubjectResponse(Subject sub) {
        return new SubjectResponse(sub.getId(), sub.getSchool().getId(), sub.getCode(), sub.getName(), sub.getType(), sub.getCredits(), sub.getGradeLevel(), sub.getStatus() != null ? sub.getStatus() : "ACTIVE");
    }

    /**
     * Auto-generates a unique subject code using first 3 letters of the name (uppercased)
     * plus a 3-digit zero-padded sequence number scoped to the school.
     * Example: "Advanced Mathematics" → prefix "MAT", checks existing MAT-XXX codes,
     * returns next available e.g. "MAT-003".
     */
    private String generateSubjectCode(String name, Long schoolId) {
        // Derive prefix: strip non-alpha, take first 3 uppercase letters
        String cleaned = name.replaceAll("[^a-zA-Z]", "").toUpperCase();
        String rawPrefix = cleaned.length() >= 3 ? cleaned.substring(0, 3) : cleaned;
        final String prefix = rawPrefix.isEmpty() ? "SUB" : rawPrefix;

        List<Subject> existing = subjectRepository.findBySchoolIdAndCodeStartingWith(schoolId, prefix + "-");

        String pattern = prefix + "-\\d+";
        int nextNumber = existing.stream()
                .map(Subject::getCode)
                .filter(code -> code != null && code.matches(pattern))
                .map(code -> {
                    try { return Integer.parseInt(code.substring(prefix.length() + 1)); }
                    catch (NumberFormatException e) { return 0; }
                })
                .max(Comparator.naturalOrder())
                .orElse(0) + 1;

        return String.format("%s-%03d", prefix, nextNumber);
    }

    private TimetablePeriodResponse toPeriodResponse(TimetablePeriod p) {
        return new TimetablePeriodResponse(p.getId(), p.getSchool().getId(), p.getPeriodNumber(), p.getName(), p.getStartTime(), p.getEndTime(), p.getIsBreak());
    }

    private ClassTeacherAssignmentResponse toAssignmentResponse(ClassTeacherAssignment a) {
        String firstName = a.getStaff().getFirstName();
        String lastName = a.getStaff().getLastName();
        String email = a.getStaff().getEmail();

        if (a.getStaff().getUserId() != null && (firstName == null || lastName == null || email == null)) {
            User user = userRepository.findById(a.getStaff().getUserId()).orElse(null);
            if (user != null) {
                if (firstName == null || lastName == null) {
                    String[] parts = user.getName() != null ? user.getName().split(" ", 2) : new String[]{"Unknown", ""};
                    if (firstName == null) firstName = parts[0];
                    if (lastName == null) lastName = parts.length > 1 ? parts[1] : "";
                }
                if (email == null) email = user.getEmail();
            }
        }

        String staffName = (firstName != null ? firstName : "") + (lastName != null && !lastName.isEmpty() ? " " + lastName : "");

        return new ClassTeacherAssignmentResponse(
                a.getId(),
                a.getSchool().getId(),
                a.getStaff().getId(),
                staffName.trim(),
                email,
                a.getSchoolClass().getId(),
                a.getSchoolClass().getName(),
                a.getSection().getId(),
                a.getSection().getName(),
                a.getAcademicYear().getId(),
                a.getAcademicYear().getName(),
                a.getStatus()
        );
    }

    // =========================================================
    // --- Class Subject Assignments (Level 2) ---
    // =========================================================

    public List<ClassSubjectAssignmentResponse> getClassSubjectAssignments(Long schoolId, Long classId, Long sectionId, Long academicYearId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");

        Long effectiveYearId = resolveActiveYear(effectiveSchoolId, academicYearId);
        if (effectiveYearId == null) return List.of();

        List<ClassSubjectAssignment> list;
        if (sectionId != null) {
            list = classSubjectAssignmentRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndAcademicYearId(
                    effectiveSchoolId, classId, sectionId, effectiveYearId);
            if (list.isEmpty() && classId != null) {
                // Fallback to class-level (section == null) assignments if section has no explicit records yet
                list = classSubjectAssignmentRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndAcademicYearId(
                        effectiveSchoolId, classId, null, effectiveYearId);
            }
        } else if (classId != null) {
            List<ClassSubjectAssignment> rawList = classSubjectAssignmentRepository.findBySchoolIdAndSchoolClassIdAndAcademicYearId(
                    effectiveSchoolId, classId, effectiveYearId);
            java.util.Map<Long, ClassSubjectAssignment> uniqueBySubject = new java.util.LinkedHashMap<>();
            for (ClassSubjectAssignment csa : rawList) {
                if (csa.getSubject() != null) {
                    uniqueBySubject.putIfAbsent(csa.getSubject().getId(), csa);
                }
            }
            list = new java.util.ArrayList<>(uniqueBySubject.values());
        } else {
            list = classSubjectAssignmentRepository.findBySchoolIdAndAcademicYearId(effectiveSchoolId, effectiveYearId);
        }
        return list.stream().map(this::toClassSubjectAssignmentResponse).toList();
    }

    @Transactional
    public List<ClassSubjectAssignmentResponse> assignSubjectsToClass(ClassSubjectAssignmentRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        School school = getSchool(effectiveSchoolId);
        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        Section explicitSection = request.sectionId() != null
                ? sectionRepository.findByIdAndSchoolId(request.sectionId(), effectiveSchoolId)
                        .orElseThrow(() -> new ResourceNotFoundException("Section not found"))
                : null;
        AcademicYear year = academicYearRepository.findByIdAndSchoolId(request.academicYearId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));

        java.util.Set<Long> requestedSubjectIds = request.subjects().stream()
                .map(ClassSubjectAssignmentRequest.SubjectEntry::subjectId)
                .collect(java.util.stream.Collectors.toSet());

        if (explicitSection != null) {
            // Section-specific assignment: remove unchecked subjects only for this section
            List<ClassSubjectAssignment> existing = classSubjectAssignmentRepository
                    .findBySchoolIdAndSchoolClassIdAndSectionIdAndAcademicYearId(
                            effectiveSchoolId, schoolClass.getId(), explicitSection.getId(), year.getId());
            for (ClassSubjectAssignment csa : existing) {
                if (csa.getSubject() != null && !requestedSubjectIds.contains(csa.getSubject().getId())) {
                    classSubjectAssignmentRepository.delete(csa);
                }
            }

            return request.subjects().stream().map(entry -> {
                Subject subject = subjectRepository.findByIdAndSchoolId(entry.subjectId(), effectiveSchoolId)
                        .orElseThrow(() -> new ResourceNotFoundException("Subject not found: " + entry.subjectId()));
                return toClassSubjectAssignmentResponse(
                        upsertClassSubjectAssignment(school, schoolClass, explicitSection, subject, year, entry.subjectType())
                );
            }).toList();
        } else {
            // Class-wide propagation: apply to all sections of this class (and class-level if no sections exist)
            List<Section> classSections = sectionRepository.findBySchoolIdAndSchoolClassId(effectiveSchoolId, schoolClass.getId());

            // Remove unchecked subjects across the class for this academic year
            List<ClassSubjectAssignment> existingAll = classSubjectAssignmentRepository
                    .findBySchoolIdAndSchoolClassIdAndAcademicYearId(effectiveSchoolId, schoolClass.getId(), year.getId());
            for (ClassSubjectAssignment csa : existingAll) {
                if (csa.getSubject() != null && !requestedSubjectIds.contains(csa.getSubject().getId())) {
                    classSubjectAssignmentRepository.delete(csa);
                }
            }

            List<ClassSubjectAssignmentResponse> responses = new java.util.ArrayList<>();
            for (var entry : request.subjects()) {
                Subject subject = subjectRepository.findByIdAndSchoolId(entry.subjectId(), effectiveSchoolId)
                        .orElseThrow(() -> new ResourceNotFoundException("Subject not found: " + entry.subjectId()));

                if (classSections.isEmpty()) {
                    ClassSubjectAssignment saved = upsertClassSubjectAssignment(
                            school, schoolClass, null, subject, year, entry.subjectType());
                    responses.add(toClassSubjectAssignmentResponse(saved));
                } else {
                    for (Section sec : classSections) {
                        ClassSubjectAssignment saved = upsertClassSubjectAssignment(
                                school, schoolClass, sec, subject, year, entry.subjectType());
                        responses.add(toClassSubjectAssignmentResponse(saved));
                    }
                }
            }
            return responses;
        }
    }

    @Transactional
    public List<ClassSubjectAssignmentResponse> appendSubjectsToClass(ClassSubjectAssignmentRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);
        School school = getSchool(effectiveSchoolId);
        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        AcademicYear year = academicYearRepository.findByIdAndSchoolId(request.academicYearId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic Year not found"));
        List<Section> sections;
        if (request.sectionId() != null) {
            Section section = sectionRepository.findByIdAndSchoolId(request.sectionId(), effectiveSchoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Section not found"));
            if (section.getSchoolClass() == null || !schoolClass.getId().equals(section.getSchoolClass().getId()))
                throw new com.school.erp.exception.BadRequestException("Section does not belong to the selected class");
            sections = List.of(section);
        } else {
            sections = sectionRepository.findBySchoolIdAndSchoolClassId(effectiveSchoolId, schoolClass.getId());
        }
        List<ClassSubjectAssignmentResponse> responses = new java.util.ArrayList<>();
        for (var entry : request.subjects()) {
            Subject subject = subjectRepository.findByIdAndSchoolId(entry.subjectId(), effectiveSchoolId)
                    .orElseThrow(() -> new ResourceNotFoundException("Subject not found: " + entry.subjectId()));
            if (sections.isEmpty()) responses.add(toClassSubjectAssignmentResponse(upsertClassSubjectAssignment(school, schoolClass, null, subject, year, entry.subjectType())));
            else for (Section section : sections) responses.add(toClassSubjectAssignmentResponse(upsertClassSubjectAssignment(school, schoolClass, section, subject, year, entry.subjectType())));
        }
        return responses;
    }

    private ClassSubjectAssignment upsertClassSubjectAssignment(
            School school,
            SchoolClass schoolClass,
            Section section,
            Subject subject,
            AcademicYear year,
            String subjectType
    ) {
        Long sectionId = section != null ? section.getId() : null;
        ClassSubjectAssignment csa = classSubjectAssignmentRepository
                .findBySchoolIdAndSchoolClassIdAndSectionIdAndSubjectIdAndAcademicYearId(
                        school.getId(), schoolClass.getId(), sectionId, subject.getId(), year.getId())
                .orElse(new ClassSubjectAssignment());

        csa.setSchool(school);
        csa.setSchoolClass(schoolClass);
        csa.setSection(section);
        csa.setSubject(subject);
        csa.setAcademicYear(year);
        csa.setSubjectType(subjectType != null ? subjectType : "CORE");
        csa.setStatus("ACTIVE");

        return classSubjectAssignmentRepository.save(csa);
    }

    @Transactional
    public void removeSubjectFromClass(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);
        ClassSubjectAssignment csa = classSubjectAssignmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Assignment not found"));
        if (!csa.getSchool().getId().equals(effectiveSchoolId)) {
            throw new ResourceNotFoundException("Assignment not found");
        }
        classSubjectAssignmentRepository.delete(csa);
    }

    // =========================================================
    // --- Student Subject Enrollments (Level 3) ---
    // =========================================================

    public List<StudentSubjectEnrollmentResponse> getStudentEnrollments(Long schoolId, Long studentId, Long academicYearId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");

        Long effectiveYearId = resolveActiveYear(effectiveSchoolId, academicYearId);
        if (effectiveYearId == null) return List.of();

        List<StudentSubjectEnrollment> list = studentId != null
                ? studentSubjectEnrollmentRepository.findBySchoolIdAndStudentIdAndAcademicYearId(effectiveSchoolId, studentId, effectiveYearId)
                : studentSubjectEnrollmentRepository.findBySchoolIdAndAcademicYearId(effectiveSchoolId, effectiveYearId);
        return list.stream().map(this::toEnrollmentResponse).toList();
    }

    @Transactional
    public StudentSubjectEnrollmentResponse enrollStudentInSubject(StudentSubjectEnrollmentRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        School school = getSchool(effectiveSchoolId);
        Student student = studentRepository.findByIdAndSchoolId(request.studentId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found"));
        Subject subject = subjectRepository.findByIdAndSchoolId(request.subjectId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Subject not found"));
        AcademicYear year = academicYearRepository.findByIdAndSchoolId(request.academicYearId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));

        // Upsert enrollment
        StudentSubjectEnrollment enrollment = studentSubjectEnrollmentRepository
                .findBySchoolIdAndStudentIdAndSubjectIdAndAcademicYearId(
                        effectiveSchoolId, student.getId(), subject.getId(), year.getId())
                .orElse(new StudentSubjectEnrollment());

        enrollment.setSchool(school);
        enrollment.setStudent(student);
        enrollment.setSubject(subject);
        enrollment.setAcademicYear(year);
        enrollment.setEnrollmentType(request.enrollmentType() != null ? request.enrollmentType() : "ELECTIVE");
        enrollment.setStatus("CONFIRMED");

        return toEnrollmentResponse(studentSubjectEnrollmentRepository.save(enrollment));
    }

    @Transactional
    public void removeStudentEnrollment(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        StudentSubjectEnrollment e = studentSubjectEnrollmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Enrollment not found"));
        if (!e.getSchool().getId().equals(effectiveSchoolId)) {
            throw new ResourceNotFoundException("Enrollment not found");
        }
        studentSubjectEnrollmentRepository.delete(e);
    }

    // =========================================================
    // --- Private Helpers ---
    // =========================================================

    private Long resolveActiveYear(Long schoolId, Long requestedYearId) {
        if (requestedYearId != null) return requestedYearId;
        return academicYearRepository.findBySchoolId(schoolId).stream()
                .filter(y -> "ACTIVE".equals(y.getStatus()))
                .findFirst()
                .map(AcademicYear::getId)
                .orElse(null);
    }

    private ClassSubjectAssignmentResponse toClassSubjectAssignmentResponse(ClassSubjectAssignment csa) {
        return new ClassSubjectAssignmentResponse(
                csa.getId(),
                csa.getSchool().getId(),
                csa.getSchoolClass().getId(),
                csa.getSchoolClass().getName(),
                csa.getSection() != null ? csa.getSection().getId() : null,
                csa.getSection() != null ? csa.getSection().getName() : null,
                csa.getSubject().getId(),
                csa.getSubject().getName(),
                csa.getSubject().getCode(),
                csa.getAcademicYear().getId(),
                csa.getAcademicYear().getName(),
                csa.getSubjectType(),
                csa.getStatus()
        );
    }

    private StudentSubjectEnrollmentResponse toEnrollmentResponse(StudentSubjectEnrollment e) {
        String studentName = e.getStudent().getFirstName() != null
                ? (e.getStudent().getFirstName() + " " + (e.getStudent().getLastName() != null ? e.getStudent().getLastName() : "")).trim()
                : e.getStudent().getName();
        return new StudentSubjectEnrollmentResponse(
                e.getId(),
                e.getSchool().getId(),
                e.getStudent().getId(),
                studentName,
                e.getStudent().getAdmissionNo(),
                e.getSubject().getId(),
                e.getSubject().getName(),
                e.getSubject().getCode(),
                e.getAcademicYear().getId(),
                e.getAcademicYear().getName(),
                e.getEnrollmentType(),
                e.getStatus()
        );
    }

    // =========================================================
    // --- Timetable Entries (Weekly Grid & Daily Schedule) ---
    // =========================================================

    public List<TimetableEntryResponse> getTimetableGrid(Long schoolId, Long classId, Long sectionId, String dayOfWeek, Long academicYearId, Long teacherId) {
        return getTimetableGrid(schoolId, classId, sectionId, dayOfWeek, academicYearId, teacherId, null);
    }

    public List<TimetableEntryResponse> getTimetableGrid(Long schoolId, Long classId, Long sectionId, String dayOfWeek, Long academicYearId, Long teacherId, Boolean mine) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");

        Long effectiveTeacherId = teacherId;
        if (Boolean.TRUE.equals(mine) && effectiveTeacherId == null) {
            com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
            if (currentUser == null || currentUser.userId() == null) {
                return List.of();
            }
            Staff staff = staffRepository.findBySchoolIdAndUserId(effectiveSchoolId, currentUser.userId())
                    .or(() -> staffRepository.findByUserId(currentUser.userId()))
                    .orElse(null);
            if (staff == null) {
                return List.of();
            }
            effectiveTeacherId = staff.getId();
        }

        Long effectiveYearId = resolveActiveYear(effectiveSchoolId, academicYearId);
        if (effectiveYearId == null) return List.of();

        List<TimetableEntry> entries;
        if (effectiveTeacherId != null) {
            if (dayOfWeek != null && !dayOfWeek.isBlank()) {
                entries = timetableEntryRepository.findBySchoolIdAndTeacherIdAndDayOfWeekAndAcademicYearId(
                        effectiveSchoolId, effectiveTeacherId, dayOfWeek.toUpperCase(), effectiveYearId);
            } else {
                entries = timetableEntryRepository.findBySchoolIdAndTeacherIdAndAcademicYearId(
                        effectiveSchoolId, effectiveTeacherId, effectiveYearId);
            }
        } else if (classId != null && sectionId != null && dayOfWeek != null && !dayOfWeek.isBlank()) {
            entries = timetableEntryRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndDayOfWeekAndAcademicYearId(
                    effectiveSchoolId, classId, sectionId, dayOfWeek.toUpperCase(), effectiveYearId);
        } else if (classId != null && sectionId != null) {
            entries = timetableEntryRepository.findBySchoolIdAndSchoolClassIdAndSectionIdAndAcademicYearId(
                    effectiveSchoolId, classId, sectionId, effectiveYearId);
        } else if (classId != null && dayOfWeek != null && !dayOfWeek.isBlank()) {
            entries = timetableEntryRepository.findBySchoolIdAndSchoolClassIdAndDayOfWeekAndAcademicYearId(
                    effectiveSchoolId, classId, dayOfWeek.toUpperCase(), effectiveYearId);
        } else if (classId != null) {
            entries = timetableEntryRepository.findBySchoolIdAndSchoolClassIdAndAcademicYearId(
                    effectiveSchoolId, classId, effectiveYearId);
        } else {
            entries = timetableEntryRepository.findAll().stream()
                    .filter(t -> t.getSchool().getId().equals(effectiveSchoolId) && t.getAcademicYear().getId().equals(effectiveYearId))
                    .toList();
        }
        return entries.stream().map(this::toTimetableEntryResponse).toList();
    }

    public List<TimetableEntryResponse> getTimetableGrid(Long schoolId, Long classId, Long sectionId, String dayOfWeek, Long academicYearId) {
        return getTimetableGrid(schoolId, classId, sectionId, dayOfWeek, academicYearId, null);
    }

    @Transactional
    public List<TimetableEntryResponse> saveTimetableGrid(BulkTimetableRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && (currentUser.role() == com.school.erp.entity.auth.UserRole.STUDENT || currentUser.role() == com.school.erp.entity.auth.UserRole.PARENT)) {
            throw new com.school.erp.exception.ForbiddenException("Students and parents cannot edit timetables");
        }
        if (currentUser != null && currentUser.role() == com.school.erp.entity.auth.UserRole.TEACHER) {
            org.springframework.security.core.Authentication auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            boolean hasPermission = auth != null && auth.getAuthorities() != null && auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("academics.class_timetable.edit") || a.getAuthority().equals("ALL"));
            if (!hasPermission) {
                List<ClassTeacherAssignmentResponse> assignments = getMyClassTeacherAssignments(effectiveSchoolId);
                boolean isAssignedClassTeacher = assignments.stream().anyMatch(a ->
                        a.classId().equals(request.classId()) &&
                        (request.sectionId() == null || a.sectionId() == null || a.sectionId().equals(request.sectionId()))
                );
                if (!isAssignedClassTeacher) {
                    throw new com.school.erp.exception.ForbiddenException("Only the assigned Class Teacher, administrators, or authorized staff can edit the timetable for this class");
                }
            }
        }

        School school = getSchool(effectiveSchoolId);
        SchoolClass schoolClass = classRepository.findByIdAndSchoolId(request.classId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Class not found"));
        Section section = request.sectionId() != null
                ? sectionRepository.findByIdAndSchoolId(request.sectionId(), effectiveSchoolId)
                        .orElseThrow(() -> new ResourceNotFoundException("Section not found"))
                : null;
        AcademicYear year = academicYearRepository.findByIdAndSchoolId(request.academicYearId(), effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Academic year not found"));

        List<TimetableEntry> savedList = new ArrayList<>();
        for (TimetableEntryRequest entryReq : request.entries()) {
            TimetablePeriod period = periodRepository.findById(entryReq.periodId())
                    .orElseThrow(() -> new ResourceNotFoundException("Period not found: " + entryReq.periodId()));

            Subject subject = entryReq.subjectId() != null
                    ? subjectRepository.findByIdAndSchoolId(entryReq.subjectId(), effectiveSchoolId).orElse(null)
                    : null;

            Staff teacher = entryReq.teacherId() != null
                    ? staffRepository.findByIdAndSchoolId(entryReq.teacherId(), effectiveSchoolId).orElse(null)
                    : null;

            Long sectionId = section != null ? section.getId() : null;
            TimetableEntry entry = timetableEntryRepository
                    .findBySchoolIdAndSchoolClassIdAndSectionIdAndAcademicYearIdAndDayOfWeekAndPeriodId(
                            effectiveSchoolId, schoolClass.getId(), sectionId, year.getId(), entryReq.dayOfWeek().toUpperCase(), period.getId())
                    .orElse(new TimetableEntry());

            entry.setSchool(school);
            entry.setSchoolClass(schoolClass);
            entry.setSection(section);
            entry.setAcademicYear(year);
            entry.setDayOfWeek(entryReq.dayOfWeek().toUpperCase());
            entry.setPeriod(period);
            entry.setSubject(subject);
            entry.setTeacher(teacher);
            entry.setRoomNumber(entryReq.roomNumber());
            entry.setStatus("ACTIVE");

            savedList.add(timetableEntryRepository.save(entry));
        }
        return savedList.stream().map(this::toTimetableEntryResponse).toList();
    }

    @Transactional
    public void deleteTimetableEntry(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "ACADEMICS");
        entitlementService.enforceSchoolActive(effectiveSchoolId);
        TimetableEntry entry = timetableEntryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Timetable entry not found"));
        if (!entry.getSchool().getId().equals(effectiveSchoolId)) {
            throw new ResourceNotFoundException("Timetable entry not found");
        }

        com.school.erp.security.AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        if (currentUser != null && (currentUser.role() == com.school.erp.entity.auth.UserRole.STUDENT || currentUser.role() == com.school.erp.entity.auth.UserRole.PARENT)) {
            throw new com.school.erp.exception.ForbiddenException("Students and parents cannot delete timetable entries");
        }
        if (currentUser != null && currentUser.role() == com.school.erp.entity.auth.UserRole.TEACHER) {
            org.springframework.security.core.Authentication auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            boolean hasPermission = auth != null && auth.getAuthorities() != null && auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("academics.class_timetable.edit") || a.getAuthority().equals("ALL"));
            if (!hasPermission) {
                Long classId = entry.getSchoolClass() != null ? entry.getSchoolClass().getId() : null;
                Long sectionId = entry.getSection() != null ? entry.getSection().getId() : null;
                List<ClassTeacherAssignmentResponse> assignments = getMyClassTeacherAssignments(effectiveSchoolId);
                boolean isAssigned = classId != null && assignments.stream().anyMatch(a ->
                        a.classId().equals(classId) && (sectionId == null || a.sectionId() == null || a.sectionId().equals(sectionId))
                );
                if (!isAssigned) {
                    throw new com.school.erp.exception.ForbiddenException("Only the assigned Class Teacher, administrators, or authorized staff can delete timetable entries for this class");
                }
            }
        }

        timetableEntryRepository.delete(entry);
    }

    private TimetableEntryResponse toTimetableEntryResponse(TimetableEntry e) {
        String teacherName = null;
        if (e.getTeacher() != null) {
            String fn = e.getTeacher().getFirstName() != null ? e.getTeacher().getFirstName() : "";
            String ln = e.getTeacher().getLastName() != null ? e.getTeacher().getLastName() : "";
            teacherName = (fn + " " + ln).trim();
            if (teacherName.isEmpty()) {
                teacherName = e.getTeacher().getDesignation() != null ? e.getTeacher().getDesignation() : ("Staff #" + e.getTeacher().getId());
            }
        }

        return new TimetableEntryResponse(
                e.getId(),
                e.getSchool().getId(),
                e.getSchoolClass().getId(),
                e.getSchoolClass().getName(),
                e.getSection() != null ? e.getSection().getId() : null,
                e.getSection() != null ? e.getSection().getName() : null,
                e.getAcademicYear().getId(),
                e.getAcademicYear().getName(),
                e.getDayOfWeek(),
                e.getPeriod().getId(),
                e.getPeriod().getPeriodNumber(),
                e.getPeriod().getName(),
                e.getPeriod().getStartTime(),
                e.getPeriod().getEndTime(),
                e.getPeriod().getIsBreak(),
                e.getSubject() != null ? e.getSubject().getId() : null,
                e.getSubject() != null ? e.getSubject().getName() : null,
                e.getSubject() != null ? e.getSubject().getCode() : null,
                e.getTeacher() != null ? e.getTeacher().getId() : null,
                teacherName,
                e.getRoomNumber(),
                e.getStatus()
        );
    }

    @Transactional(readOnly = true)
    public List<SubjectDirectoryItemResponse> getSubjectDirectory(Long schoolId, Long academicYearId, Long classId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        Long effectiveYearId = resolveActiveYear(effectiveSchoolId, academicYearId);

        List<SubjectDirectoryItemResponse> result = new ArrayList<>();
        java.util.Set<String> processedScheduleKeys = new java.util.HashSet<>();
        java.util.Set<Long> processedSubjectIds = new java.util.HashSet<>();

        // 1. Live Timetable Entries (Primary Source for Schedule-Aware Subject Offerings)
        List<TimetableEntry> timetableEntries = effectiveYearId != null
                ? timetableEntryRepository.findBySchoolIdAndAcademicYearId(effectiveSchoolId, effectiveYearId)
                : timetableEntryRepository.findBySchoolId(effectiveSchoolId);

        if (timetableEntries.isEmpty()) {
            timetableEntries = timetableEntryRepository.findBySchoolId(effectiveSchoolId);
        }

        for (TimetableEntry te : timetableEntries) {
            Subject sub = te.getSubject();
            if (sub == null) continue;

            Long cId = te.getSchoolClass() != null ? te.getSchoolClass().getId() : null;
            if (classId != null && !classId.equals(cId)) {
                continue;
            }

            Long sId = te.getSection() != null ? te.getSection().getId() : null;
            Staff teacher = te.getTeacher();
            Long teacherId = teacher != null ? teacher.getId() : null;

            // Deduplicate same subject offered in same class/section by same teacher
            String scheduleKey = sub.getId() + "_" + (cId != null ? cId : 0) + "_" + (sId != null ? sId : 0) + "_" + (teacherId != null ? teacherId : 0);
            if (!processedScheduleKeys.add(scheduleKey)) {
                continue;
            }
            processedSubjectIds.add(sub.getId());

            String teacherName = null;
            String teacherEmail = null;
            String teacherDesignation = null;
            String teacherDept = null;
            if (teacher != null) {
                String fn = teacher.getFirstName() != null ? teacher.getFirstName() : "";
                String ln = teacher.getLastName() != null ? teacher.getLastName() : "";
                teacherName = (fn + " " + ln).trim();
                teacherEmail = teacher.getEmail();
                teacherDesignation = teacher.getDesignation();
                teacherDept = teacher.getDepartment();
            }

            result.add(new SubjectDirectoryItemResponse(
                    sub.getId(),
                    sub.getName(),
                    sub.getCode(),
                    sub.getType() != null ? sub.getType() : "THEORY",
                    sub.getCredits(),
                    sub.getGradeLevel(),
                    cId,
                    te.getSchoolClass() != null ? te.getSchoolClass().getName() : null,
                    sId,
                    te.getSection() != null ? te.getSection().getName() : null,
                    te.getAcademicYear() != null ? te.getAcademicYear().getName() : null,
                    teacherId,
                    teacherName,
                    teacherEmail,
                    teacherDesignation,
                    teacherDept,
                    sub.getStatus() != null ? sub.getStatus() : "ACTIVE"
            ));
        }

        // 2. HR User Assignments (Secondary Source for subject_teacher assignments)
        List<UserAssignment> userAssignments = userAssignmentRepository.findBySchoolIdAndAssignmentTypeAndIsActiveTrue(effectiveSchoolId, "subject_teacher");
        for (UserAssignment ua : userAssignments) {
            if (ua.getSubjectId() == null) continue;
            Long cId = ua.getClassId();
            if (classId != null && !classId.equals(cId)) {
                continue;
            }
            Long sId = ua.getSectionId();

            String lookupPrefix = ua.getSubjectId() + "_" + (cId != null ? cId : 0) + "_" + (sId != null ? sId : 0) + "_";
            boolean alreadyMapped = processedScheduleKeys.stream().anyMatch(k -> k.startsWith(lookupPrefix));
            if (alreadyMapped) continue;

            Optional<Subject> subOpt = subjectRepository.findById(ua.getSubjectId());
            if (subOpt.isEmpty()) continue;
            Subject sub = subOpt.get();

            Long userId = ua.getUser() != null ? ua.getUser().getId() : null;
            Optional<Staff> staffOpt = userId != null
                    ? staffRepository.findBySchoolIdAndUserId(effectiveSchoolId, userId)
                    : Optional.empty();
            Staff teacher = staffOpt.orElse(null);
            Long teacherId = teacher != null ? teacher.getId() : null;

            String scheduleKey = sub.getId() + "_" + (cId != null ? cId : 0) + "_" + (sId != null ? sId : 0) + "_" + (teacherId != null ? teacherId : 0);
            if (!processedScheduleKeys.add(scheduleKey)) continue;
            processedSubjectIds.add(sub.getId());

            String className = null;
            if (cId != null) {
                className = classRepository.findById(cId).map(SchoolClass::getName).orElse(null);
            }
            String sectionName = null;
            if (sId != null) {
                sectionName = sectionRepository.findById(sId).map(Section::getName).orElse(null);
            }

            String teacherName = null;
            String teacherEmail = null;
            String teacherDesignation = null;
            String teacherDept = null;
            if (teacher != null) {
                String fn = teacher.getFirstName() != null ? teacher.getFirstName() : "";
                String ln = teacher.getLastName() != null ? teacher.getLastName() : "";
                teacherName = (fn + " " + ln).trim();
                teacherEmail = teacher.getEmail();
                teacherDesignation = teacher.getDesignation();
                teacherDept = teacher.getDepartment();
            }

            result.add(new SubjectDirectoryItemResponse(
                    sub.getId(),
                    sub.getName(),
                    sub.getCode(),
                    sub.getType() != null ? sub.getType() : "THEORY",
                    sub.getCredits(),
                    sub.getGradeLevel(),
                    cId,
                    className,
                    sId,
                    sectionName,
                    null,
                    teacherId,
                    teacherName,
                    teacherEmail,
                    teacherDesignation,
                    teacherDept,
                    sub.getStatus() != null ? sub.getStatus() : "ACTIVE"
            ));
        }

        // 3. Class Subject Assignments (Level 2 Syllabus if any exist)
        List<ClassSubjectAssignment> csaList = effectiveYearId != null
                ? classSubjectAssignmentRepository.findBySchoolIdAndAcademicYearId(effectiveSchoolId, effectiveYearId)
                : classSubjectAssignmentRepository.findBySchoolId(effectiveSchoolId);
        for (ClassSubjectAssignment csa : csaList) {
            Subject sub = csa.getSubject();
            if (sub == null) continue;
            Long cId = csa.getSchoolClass() != null ? csa.getSchoolClass().getId() : null;
            if (classId != null && !classId.equals(cId)) continue;
            Long sId = csa.getSection() != null ? csa.getSection().getId() : null;

            String lookupPrefix = sub.getId() + "_" + (cId != null ? cId : 0) + "_" + (sId != null ? sId : 0) + "_";
            boolean alreadyMapped = processedScheduleKeys.stream().anyMatch(k -> k.startsWith(lookupPrefix));
            if (alreadyMapped) continue;

            processedScheduleKeys.add(lookupPrefix + "0");
            processedSubjectIds.add(sub.getId());

            result.add(new SubjectDirectoryItemResponse(
                    sub.getId(),
                    sub.getName(),
                    sub.getCode(),
                    sub.getType() != null ? sub.getType() : "THEORY",
                    sub.getCredits(),
                    sub.getGradeLevel(),
                    cId,
                    csa.getSchoolClass() != null ? csa.getSchoolClass().getName() : null,
                    sId,
                    csa.getSection() != null ? csa.getSection().getName() : null,
                    csa.getAcademicYear() != null ? csa.getAcademicYear().getName() : null,
                    null, null, null, null, null,
                    sub.getStatus() != null ? sub.getStatus() : "ACTIVE"
            ));
        }

        // 4. Standalone unassigned subjects (only when no class filter is requested)
        if (classId == null) {
            List<Subject> allSchoolSubjects = subjectRepository.findBySchoolId(effectiveSchoolId);
            for (Subject sub : allSchoolSubjects) {
                if (!processedSubjectIds.contains(sub.getId())) {
                    processedSubjectIds.add(sub.getId());
                    result.add(new SubjectDirectoryItemResponse(
                            sub.getId(),
                            sub.getName(),
                            sub.getCode(),
                            sub.getType() != null ? sub.getType() : "THEORY",
                            sub.getCredits(),
                            sub.getGradeLevel(),
                            null, null, null, null, null,
                            null, null, null, null, null,
                            sub.getStatus() != null ? sub.getStatus() : "ACTIVE"
                    ));
                }
            }
        }

        return result;
    }
}


