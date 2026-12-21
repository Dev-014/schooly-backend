package com.school.erp.service.student;

import com.school.erp.dto.catalog.EntitlementEvaluationDto;
import com.school.erp.dto.student.*;
import com.school.erp.entity.academic.AcademicYear;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserSchoolRole;
import com.school.erp.entity.student.*;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.academic.AcademicYearRepository;
import com.school.erp.repository.academic.SchoolClassRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserSchoolRoleRepository;
import com.school.erp.repository.student.*;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.auth.RoleSyncService;
import com.school.erp.service.finance.FeeDueService;
import com.school.erp.service.superadmin.EntitlementService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Service
@Transactional(readOnly = true)
public class StudentService {

    private static final org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder DEFAULT_PASSWORD_ENCODER =
            new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();

    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final SchoolClassRepository schoolClassRepository;
    private final SectionRepository sectionRepository;
    private final StudentDocumentRepository documentRepository;
    private final AuthContextService authContextService;
    private final EntitlementService entitlementService;
    private final AcademicYearRepository academicYearRepository;
    private final StudentCategoryRepository studentCategoryRepository;
    private final StudentHouseRepository studentHouseRepository;
    private final FamilyRepository familyRepository;
    private final FeeDueService feeDueService;
    private final UserRepository userRepository;
    private final UserSchoolRoleRepository userSchoolRoleRepository;
    private final StudentParentRepository studentParentRepository;
    private final RoleSyncService roleSyncService;

    public StudentService(
            StudentRepository studentRepository,
            SchoolRepository schoolRepository,
            SchoolClassRepository schoolClassRepository,
            SectionRepository sectionRepository,
            StudentDocumentRepository documentRepository,
            AuthContextService authContextService,
            EntitlementService entitlementService,
            AcademicYearRepository academicYearRepository,
            StudentCategoryRepository studentCategoryRepository,
            StudentHouseRepository studentHouseRepository,
            FamilyRepository familyRepository,
            FeeDueService feeDueService,
            UserRepository userRepository,
            UserSchoolRoleRepository userSchoolRoleRepository,
            StudentParentRepository studentParentRepository,
            RoleSyncService roleSyncService
    ) {
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.schoolClassRepository = schoolClassRepository;
        this.sectionRepository = sectionRepository;
        this.documentRepository = documentRepository;
        this.authContextService = authContextService;
        this.entitlementService = entitlementService;
        this.academicYearRepository = academicYearRepository;
        this.studentCategoryRepository = studentCategoryRepository;
        this.studentHouseRepository = studentHouseRepository;
        this.familyRepository = familyRepository;
        this.feeDueService = feeDueService;
        this.userRepository = userRepository;
        this.userSchoolRoleRepository = userSchoolRoleRepository;
        this.studentParentRepository = studentParentRepository;
        this.roleSyncService = roleSyncService;
    }

    public org.springframework.data.domain.Page<StudentResponse> getAllStudents(
            Long schoolId, Long classId, Long sectionId, String search, org.springframework.data.domain.Pageable pageable) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        String cleanSearch = (search != null && !search.trim().isEmpty()) ? search.trim() : null;
        org.springframework.data.domain.Page<Student> page =
                studentRepository.findBySchoolIdAndSearchAndClassIdAndSectionId(
                        effectiveSchoolId, cleanSearch, classId, sectionId, pageable);
        List<StudentResponse> content = toResponses(page.getContent());
        return new org.springframework.data.domain.PageImpl<>(content, pageable, page.getTotalElements());
    }

    public String exportStudentsCsv(Long schoolId, Long classId, Long sectionId, String search) {
        List<StudentResponse> students = getAllStudents(schoolId, classId, sectionId, search);
        StringBuilder sb = new StringBuilder();
        sb.append("admission_no,first_name,last_name,date_of_birth,gender,admission_date,class_name,section_name,")
          .append("guardian_name,guardian_relation,guardian_phone,guardian_email,guardian_occupation,")
          .append("roll_number,blood_group,religion,nationality,previous_school,address,permanent_address\n");
        for (StudentResponse s : students) {
            sb.append(csvCell(s.admissionNo())).append(',')
              .append(csvCell(s.firstName())).append(',')
              .append(csvCell(s.lastName())).append(',')
              .append(csvCell(s.dateOfBirth() != null ? s.dateOfBirth().toString() : "")).append(',')
              .append(csvCell(s.gender())).append(',')
              .append(csvCell(s.admissionDate() != null ? s.admissionDate().toString() : "")).append(',')
              .append(csvCell(s.className())).append(',')
              .append(csvCell(s.sectionName())).append(',')
              .append(csvCell(s.guardianName())).append(',')
              .append(csvCell(s.guardianRelation())).append(',')
              .append(csvCell(s.guardianPhone())).append(',')
              .append(csvCell(s.guardianEmail())).append(',')
              .append(csvCell(s.guardianOccupation())).append(',')
              .append(csvCell(s.rollNumber())).append(',')
              .append(csvCell(s.bloodGroup())).append(',')
              .append(csvCell(s.religion())).append(',')
              .append(csvCell(s.nationality())).append(',')
              .append(csvCell(s.previousSchool())).append(',')
              .append(csvCell(s.address())).append(',')
              .append(csvCell("")).append('\n');
        }
        return sb.toString();
    }

    private static String csvCell(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    public List<StudentResponse> getAllStudents(Long schoolId, Long classId, Long sectionId, String search) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        List<Student> students;
        if (classId != null && sectionId != null) {
            students = studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(effectiveSchoolId, classId, sectionId);
        } else if (classId != null) {
            students = studentRepository.findBySchoolIdAndSchoolClassId(effectiveSchoolId, classId);
        } else if (sectionId != null) {
            students = studentRepository.findBySchoolIdAndSectionId(effectiveSchoolId, sectionId);
        } else {
            students = studentRepository.findBySchoolId(effectiveSchoolId);
        }

        if (search != null && !search.trim().isEmpty()) {
            String q = search.toLowerCase();
            students = students.stream().filter(s -> {
                String name = (s.getName() != null ? s.getName() : "") + 
                             (s.getFirstName() != null ? s.getFirstName() : "") + 
                             (s.getLastName() != null ? s.getLastName() : "");
                String admissionNo = s.getAdmissionNo() != null ? s.getAdmissionNo() : "";
                return name.toLowerCase().contains(q) || admissionNo.toLowerCase().contains(q);
            }).toList();
        }

        return toResponses(students);
    }

    public StudentResponse getStudentById(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        return toResponse(findStudentByIdAndSchoolId(id, effectiveSchoolId));
    }

    public StudentStatsResponse getStudentStats(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        List<Student> all = studentRepository.findBySchoolId(effectiveSchoolId);
        long total = all.size();
        long active = all.stream().filter(s -> "ACTIVE".equalsIgnoreCase(s.getStatus())).count();
        long inactive = total - active;
        int maxAllowed = entitlementService.getMaxAllowedStudents(effectiveSchoolId);
        EntitlementEvaluationDto eval = entitlementService.evaluateEntitlements(effectiveSchoolId);
        return new StudentStatsResponse(total, active, inactive, maxAllowed, eval.getActivePlanCode(), eval.getActivePlanName());
    }

    @Transactional
    public StudentResponse createStudent(StudentRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceStudentQuota(effectiveSchoolId);

        School school = getSchool(effectiveSchoolId);
        SchoolClass schoolClass = getClass(request.classId(), effectiveSchoolId);
        Student student = new Student();
        mapRequestToEntity(student, request, school, schoolClass);

        if (student.getAcademicYearId() == null) {
            Long activeYearId = academicYearRepository.findBySchoolId(effectiveSchoolId).stream()
                    .filter(y -> "ACTIVE".equalsIgnoreCase(y.getStatus()))
                    .findFirst()
                    .map(AcademicYear::getId)
                    .orElse(null);
            student.setAcademicYearId(activeYearId);
        }

        if (student.getName() == null || student.getName().isBlank()) {
            String combined = ((request.firstName() != null ? request.firstName() : "") + " " + (request.lastName() != null ? request.lastName() : "")).trim();
            student.setName(combined.isEmpty() ? "Student " + request.admissionNo() : combined);
        }

        student = studentRepository.save(student);
        
        try {
            feeDueService.generateBaseDuesForNewStudent(student.getId(), effectiveSchoolId);
        } catch (Exception e) {
            log.error("Failed to generate base dues for studentId={}: {}", student.getId(), e.getMessage(), e);
        }

        linkParentAccount(student, effectiveSchoolId, true);

        return toResponse(student);
    }

    @Transactional
    public StudentResponse updateStudent(Long id, Long schoolId, StudentRequest request) {
        authContextService.validateSameSchool(schoolId, request.schoolId());
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId != null ? schoolId : request.schoolId());
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Student student = findStudentByIdAndSchoolId(id, effectiveSchoolId);
        School school = getSchool(effectiveSchoolId);
        SchoolClass schoolClass = getClass(request.classId(), effectiveSchoolId);
        mapRequestToEntity(student, request, student.getSchool(), student.getSchoolClass());
        Student saved = studentRepository.save(student);

        linkParentAccount(saved, effectiveSchoolId);

        return toResponse(saved);
    }

    @Transactional
    public void deleteStudent(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Student student = findStudentByIdAndSchoolId(id, effectiveSchoolId);
        studentRepository.delete(student);
    }

    @Transactional
    public int promoteStudents(Long schoolId, StudentPromotionRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        SchoolClass targetClass = getClass(request.targetClassId(), effectiveSchoolId);
        int promotedCount = 0;
        for (Long studentId : request.studentIds()) {
            Student student = studentRepository.findByIdAndSchoolId(studentId, effectiveSchoolId).orElse(null);
            if (student != null) {
                student.setSchoolClass(targetClass);
                if (request.targetSectionId() != null) {
                    student.setSectionId(request.targetSectionId());
                }
                if (request.targetAcademicYearId() != null) {
                    student.setAcademicYearId(request.targetAcademicYearId());
                }
                studentRepository.save(student);
                promotedCount++;
            }
        }
        return promotedCount;
    }

    @Transactional
    public List<StudentResponse> bulkImportStudents(Long schoolId, List<StudentRequest> requests) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        long currentCount = studentRepository.countBySchoolId(effectiveSchoolId);
        int maxAllowed = entitlementService.getMaxAllowedStudents(effectiveSchoolId);
        if (maxAllowed > 0 && currentCount + requests.size() > maxAllowed) {
            throw new BadRequestException(
                    "Bulk import (" + requests.size() + " students) exceeds student quota limit (" + currentCount + "/" + maxAllowed + ") for your active subscription tier."
            );
        }

        School school = getSchool(effectiveSchoolId);
        List<StudentResponse> responses = new ArrayList<>();
        for (StudentRequest req : requests) {
            SchoolClass schoolClass = getClass(req.classId(), effectiveSchoolId);
            Student student = new Student();
            mapRequestToEntity(student, req, school, schoolClass);
            Student saved = studentRepository.save(student);
            responses.add(toResponse(saved));
        }
        return responses;
    }

    public List<StudentDocumentResponse> getStudentDocuments(Long studentId, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        findStudentByIdAndSchoolId(studentId, effectiveSchoolId);
        return documentRepository.findByStudentIdAndSchoolId(studentId, effectiveSchoolId).stream()
                .map(this::toDocumentResponse)
                .toList();
    }

    public List<StudentResponse> searchStudents(String query, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        String searchQuery = query.toLowerCase();
        return studentRepository.findBySchoolId(effectiveSchoolId).stream()
                .filter(s -> {
                    String name = (s.getName() != null ? s.getName() : "") + 
                                 (s.getFirstName() != null ? s.getFirstName() : "") + 
                                 (s.getLastName() != null ? s.getLastName() : "");
                    String admissionNo = s.getAdmissionNo() != null ? s.getAdmissionNo() : "";
                    return name.toLowerCase().contains(searchQuery) || 
                           admissionNo.toLowerCase().contains(searchQuery);
                })
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public StudentDocumentResponse addStudentDocument(Long studentId, Long schoolId, StudentDocumentRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        Student student = findStudentByIdAndSchoolId(studentId, effectiveSchoolId);
        School school = getSchool(effectiveSchoolId);

        StudentDocument doc = new StudentDocument();
        doc.setStudent(student);
        doc.setSchool(school);
        doc.setDocumentName(request.documentName());
        doc.setDocumentType(request.documentType() != null ? request.documentType() : "GENERAL");
        doc.setFileUrl(request.fileUrl());
        return toDocumentResponse(documentRepository.save(doc));
    }

    @Transactional
    public void deleteStudentDocument(Long documentId, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        entitlementService.enforceModuleAccess(effectiveSchoolId, "STUDENT_INFO");
        entitlementService.enforceSchoolActive(effectiveSchoolId);

        StudentDocument doc = documentRepository.findByIdAndSchoolId(documentId, effectiveSchoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found"));
        documentRepository.delete(doc);
    }

    private Student findStudentByIdAndSchoolId(Long id, Long schoolId) {
        return studentRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Student not found for id " + id + " and schoolId " + schoolId
                ));
    }

    private School getSchool(Long schoolId) {
        return schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found for id " + schoolId));
    }

    private SchoolClass getClass(Long classId, Long schoolId) {
        return schoolClassRepository.findByIdAndSchoolId(classId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Class not found for id " + classId + " and schoolId " + schoolId
                ));
    }

    private void mapRequestToEntity(Student student, StudentRequest request, School school, SchoolClass schoolClass) {
        student.setUserId(request.userId());
        student.setName(request.name());
        student.setAdmissionNo(request.admissionNo());
        student.setRollNumber(request.rollNumber());
        student.setStatus(request.status());
        student.setAdmissionDate(request.admissionDate());
        student.setSectionId(request.sectionId());
        student.setAcademicYearId(request.academicYearId());
        student.setSchool(school);
        student.setSchoolClass(schoolClass);
        student.setFirstName(request.firstName());
        student.setLastName(request.lastName());
        student.setGender(request.gender());
        student.setDateOfBirth(request.dateOfBirth());
        student.setBloodGroup(request.bloodGroup());
        student.setReligion(request.religion());
        student.setNationality(request.nationality());
        student.setPreviousSchool(request.previousSchool());
        student.setAddress(request.address());
        student.setPermanentAddress(request.permanentAddress() != null ? request.permanentAddress() : request.address());
        student.setPhotoUrl(request.photoUrl());
        student.setGuardianName(request.guardianName());
        student.setGuardianRelation(request.guardianRelation());
        student.setGuardianPhone(request.guardianPhone());
        student.setAlternatePhone(request.alternatePhone());
        student.setGuardianEmail(request.guardianEmail());
        student.setGuardianOccupation(request.guardianOccupation());
        if (request.motherName() != null) {
            student.setMotherName(request.motherName().trim());
        }

        if (request.categoryId() != null) {
            student.setCategory(studentCategoryRepository.findById(request.categoryId()).orElse(null));
        } else {
            student.setCategory(null);
        }

        if (request.houseId() != null) {
            student.setHouse(studentHouseRepository.findById(request.houseId()).orElse(null));
        } else {
            student.setHouse(null);
        }

        if (request.familyId() != null) {
            student.setFamily(familyRepository.findById(request.familyId()).orElse(null));
        } else {
            student.setFamily(null);
        }
    }

    private List<StudentResponse> toResponses(List<Student> students) {
        if (students.isEmpty()) {
            return List.of();
        }
        java.util.Set<Long> sectionIds = students.stream()
                .map(Student::getSectionId)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());
        java.util.Map<Long, String> sectionNames = new java.util.HashMap<>();
        if (!sectionIds.isEmpty()) {
            sectionRepository.findAllById(sectionIds)
                    .forEach(sec -> sectionNames.put(sec.getId(), sec.getName()));
        }
        return students.stream()
                .map(s -> toResponse(s, s.getSectionId() != null ? sectionNames.get(s.getSectionId()) : null))
                .toList();
    }

    private StudentResponse toResponse(Student student) {
        String sectionName = null;
        if (student.getSectionId() != null) {
            sectionName = sectionRepository.findById(student.getSectionId())
                    .map(com.school.erp.entity.academic.Section::getName)
                    .orElse(null);
        }
        return toResponse(student, sectionName);
    }

    private StudentResponse toResponse(Student student, String sectionName) {
        return new StudentResponse(
                student.getId(),
                student.getUserId(),
                student.getName(),
                student.getAdmissionNo(),
                student.getRollNumber(),
                student.getStatus(),
                student.getAdmissionDate(),
                student.getSchool().getId(),
                student.getSchoolClass().getId(),
                student.getSchoolClass().getName(),
                student.getSectionId(),
                sectionName,
                student.getAcademicYearId(),
                student.getFirstName(),
                student.getLastName(),
                student.getGender(),
                student.getDateOfBirth(),
                student.getBloodGroup(),
                student.getReligion(),
                student.getNationality(),
                student.getPreviousSchool(),
                student.getAddress(),
                student.getPhotoUrl(),
                student.getGuardianName(),
                student.getGuardianRelation(),
                student.getGuardianPhone(),
                student.getAlternatePhone(),
                student.getGuardianEmail(),
                student.getGuardianOccupation(),
                student.getMotherName(),
                student.getCategory() != null ? student.getCategory().getId() : null,
                student.getHouse() != null ? student.getHouse().getId() : null,
                student.getFamily() != null ? student.getFamily().getId() : null
        );
    }

    private StudentDocumentResponse toDocumentResponse(StudentDocument doc) {
        return new StudentDocumentResponse(
                doc.getId(),
                doc.getStudent().getId(),
                doc.getSchool().getId(),
                doc.getDocumentName(),
                doc.getDocumentType(),
                doc.getFileUrl(),
                doc.getUploadedAt()
        );
    }

    public void linkParentAccount(Student student, Long schoolId) {
        linkParentAccount(student, schoolId, false);
    }

    private void linkParentAccount(Student student, Long schoolId, boolean isNewStudent) {
        String phone = (student.getGuardianPhone() != null && !student.getGuardianPhone().isBlank())
                ? student.getGuardianPhone().trim()
                : ((student.getFatherPhone() != null && !student.getFatherPhone().isBlank())
                        ? student.getFatherPhone().trim()
                        : ((student.getMotherPhone() != null && !student.getMotherPhone().isBlank())
                                ? student.getMotherPhone().trim()
                                : null));
        if (phone == null || phone.isBlank()) {
            return;
        }

        String parentName = (student.getFatherName() != null && !student.getFatherName().isBlank())
                ? student.getFatherName().trim()
                : ((student.getGuardianName() != null && !student.getGuardianName().isBlank())
                        ? student.getGuardianName().trim()
                        : ((student.getMotherName() != null && !student.getMotherName().isBlank())
                                ? student.getMotherName().trim()
                                : "Parent of " + student.getName()));

        // 1. Create or Find User
        User user = userRepository.findByPhone(phone).orElse(null);
        if (user == null) {
            user = new User();
            user.setPhone(phone);
            user.setName(parentName);
            user.setEmail(student.getGuardianEmail());
            user.setStatus("ACTIVE");
            user.setPasswordHash(DEFAULT_PASSWORD_ENCODER.encode("schooly123")); // Default password
            user = userRepository.save(user);
        } else {
            // Overwrite name to match the latest admission (as per user preference)
            if (user.getName() == null || user.getName().toLowerCase().contains("michael") || "Parent".equalsIgnoreCase(user.getName())) {
                user.setName(parentName);
                userRepository.save(user);
            }
        }

        // 2. Assign Role if not present
        List<UserSchoolRole> userRoles = userSchoolRoleRepository.findByUserIdAndStatusIgnoreCase(user.getId(), "ACTIVE");
        boolean hasParentRole = userRoles.stream().anyMatch(r -> "PARENT".equalsIgnoreCase(r.getRole().name()) && r.getSchool().getId().equals(schoolId));
        if (!hasParentRole) {
            UserSchoolRole usr = new UserSchoolRole();
            usr.setUser(user);
            usr.setSchool(student.getSchool());
            usr.setRole(UserRole.PARENT);
            usr.setStatus("ACTIVE");
            usr = userSchoolRoleRepository.save(usr);
            roleSyncService.syncUserSchoolRole(usr);
        }

        // 3. Unlink any previous parent if phone changed (skip for newly created students)
        boolean isLinked = false;
        if (!isNewStudent) {
            List<StudentParent> existingLinks = studentParentRepository.findByIdStudentId(student.getId());
            for (StudentParent sp : existingLinks) {
                if (sp.getParentUser() != null && !sp.getParentUser().getId().equals(user.getId())) {
                    studentParentRepository.delete(sp);
                }
            }
            isLinked = studentParentRepository.findByIdParentUserIdAndStudentId(user.getId(), student.getId()).isPresent();
        }

        // 4. Link Student and Parent
        if (!isLinked) {
            StudentParent link = new StudentParent();
            link.setId(new StudentParentId(student.getId(), user.getId()));
            link.setStudent(student);
            link.setParentUser(user);
            link.setRelation(student.getGuardianRelation() != null ? student.getGuardianRelation() : "Guardian");
            link.setPrimary(true); // Default to primary for first admission
            studentParentRepository.save(link);
        }
    }
}
