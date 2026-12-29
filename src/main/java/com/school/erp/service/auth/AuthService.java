package com.school.erp.service.auth;

import com.school.erp.dto.auth.*;
import com.school.erp.entity.auth.*;
import com.school.erp.entity.academic.SchoolClass;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.student.StudentParent;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.exception.UnauthorizedException;
import com.school.erp.repository.auth.*;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.JwtUtil;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.service.auth.RoleSyncService;
import com.school.erp.entity.auth.RoleArchetype;
import com.school.erp.entity.auth.UserRoleMapping;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.dto.auth.PersonaDto;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AuthService {

    private final UserRepository userRepository;
    private final UserRoleMappingRepository userRoleMappingRepository;
    private final AuthSessionRepository authSessionRepository;
    private final StudentParentRepository studentParentRepository;
    private final SchoolRepository schoolRepository;
    private final StudentRepository studentRepository;
    private final JwtUtil jwtUtil;

    private final AuthorizationService authorizationService;
    private final RoleSyncService roleSyncService;
    private final com.school.erp.repository.auth.RolePermissionRepository rolePermissionRepository;
    private static final org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder PASSWORD_ENCODER =
            new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();

    public AuthService(
            UserRepository userRepository,
            UserRoleMappingRepository userRoleMappingRepository,
            AuthSessionRepository authSessionRepository,
            StudentParentRepository studentParentRepository,
            SchoolRepository schoolRepository,
            StudentRepository studentRepository,
            JwtUtil jwtUtil,
            AuthorizationService authorizationService,
            RoleSyncService roleSyncService,
            com.school.erp.repository.auth.RolePermissionRepository rolePermissionRepository
    ) {
        this.userRepository = userRepository;
        this.userRoleMappingRepository = userRoleMappingRepository;
        this.authSessionRepository = authSessionRepository;
        this.studentParentRepository = studentParentRepository;
        this.schoolRepository = schoolRepository;
        this.studentRepository = studentRepository;
        this.jwtUtil = jwtUtil;
        this.authorizationService = authorizationService;
        this.roleSyncService = roleSyncService;
        this.rolePermissionRepository = rolePermissionRepository;
    }

    // ──────────────────────────────────────────────
    // LOGIN
    // ──────────────────────────────────────────────
    @Transactional
    public AuthUserResponse loginOrSignup(String phone) {
        boolean isNew = false;
        User user = userRepository.findByPhone(phone).orElse(null);
        if (user == null) {
            List<Student> guardianStudents = (phone == null || phone.isBlank())
                    ? List.of()
                    : studentRepository.findByGuardianPhone(phone.trim());
            if (guardianStudents.isEmpty()) {
                throw new UnauthorizedException(
                        "No account found for phone number: " + phone + ". Please contact your school administrator."
                );
            }
            user = userRepository.save(newUser(phone));
            isNew = true;
        }
        if (user.getStatus() != null && !"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw new UnauthorizedException("User account is inactive. Please contact your school administrator.");
        }
        linkGuardianStudentsIfAny(user, phone);
        return toUserResponse(user, isNew);
    }

    private void linkGuardianStudentsIfAny(User user, String phone) {
        if (phone == null || phone.isBlank()) return;
        List<Student> guardianStudents = studentRepository.findByGuardianPhone(phone.trim());
        if (guardianStudents.isEmpty()) return;
        for (Student s : guardianStudents) {
            var linkId = new com.school.erp.entity.student.StudentParentId(s.getId(), user.getId());
            if (!studentParentRepository.existsById(linkId)) {
                String relation = (s.getGuardianRelation() != null && !s.getGuardianRelation().isBlank())
                        ? s.getGuardianRelation().trim()
                        : "GUARDIAN";
                StudentParent sp = new StudentParent();
                sp.setId(linkId);
                sp.setStudent(s);
                sp.setParentUser(user);
                sp.setRelation(relation);
                sp.setPrimary(true);
                studentParentRepository.save(sp);
            }
        }
    }

    @Transactional
    public AuthTokenResponse loginStudentWithCredentials(StudentLoginRequest request, String deviceInfo) {
        // Find Student by admissionNo and optional schoolCode
        Student student;
        if (request.schoolCode() != null && !request.schoolCode().isBlank()) {
            School school = schoolRepository.findByCode(request.schoolCode().trim())
                    .orElseThrow(() -> new UnauthorizedException("School not found with code: " + request.schoolCode()));
            student = studentRepository.findBySchoolIdAndAdmissionNo(school.getId(), request.admissionNo().trim())
                    .orElseThrow(() -> new UnauthorizedException("Student not found for admission number: " + request.admissionNo() + " in school " + request.schoolCode()));
        } else {
            List<Student> matchingStudents = studentRepository.findAllByAdmissionNo(request.admissionNo().trim());
            if (matchingStudents.isEmpty()) {
                throw new UnauthorizedException("Student not found for admission number: " + request.admissionNo());
            }
            if (matchingStudents.size() > 1) {
                throw new UnauthorizedException("Multiple schools found for admission number: " + request.admissionNo() + ". Please provide your School Code.");
            }
            student = matchingStudents.get(0);
        }
        
        if (student.getUserId() == null) {
            throw new UnauthorizedException("Student account is not fully set up.");
        }

        User user = userRepository.findById(student.getUserId())
                .orElseThrow(() -> new UnauthorizedException("User not found"));
        
        // Verify Password
        org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
        if (user.getPasswordHash() == null || !encoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedException("Invalid password");
        }

        if (!"ACTIVE".equals(user.getStatus())) {
            throw new UnauthorizedException("User account is not active");
        }

        Long schoolId = student.getSchool().getId();
        UserRole role = UserRole.STUDENT;

        String accessToken = jwtUtil.generateAccessToken(user.getId(), schoolId, role);
        String refreshToken = jwtUtil.generateRefreshToken(user.getId(), schoolId, role);

        AuthSession session = new AuthSession();
        session.setUser(user);
        session.setSchool(student.getSchool());
        session.setAccessToken(accessToken);
        session.setRefreshToken(refreshToken);
        authSessionRepository.save(session);

        List<PermissionContextDto> permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_student_global")
                .stream()
                .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                .toList();

        PersonaDto persona = new PersonaDto("STUDENT", "STUDENT", RoleArchetype.STUDENT);

        return new AuthTokenResponse(
                user.getId(),
                schoolId,
                student.getId(),   // Pass studentId so frontend can use it directly
                user.getName() != null ? user.getName() : "",
                "STUDENT",
                accessToken,
                refreshToken,
                permissions,
                List.of(persona),
                persona
        );
    }

    @Transactional
    public LoginVerifyResponse verifyOtp(OtpVerifyRequest request, String deviceInfo) {
        if (!"1111".equals(request.otp())) {
            throw new UnauthorizedException("Invalid 4-digit verification code");
        }

        User user = userRepository.findByPhone(request.phone())
                .orElseThrow(() -> new UnauthorizedException("User not found for phone " + request.phone()));

        if (user.getStatus() != null && !"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw new UnauthorizedException("User account is inactive. Please contact your school administrator.");
        }

        return buildLoginVerifyResponse(user, deviceInfo);
    }

    @Transactional
    public LoginVerifyResponse loginWithCredentials(CredentialLoginRequest request, String deviceInfo) {
        String rawIdentifier = request.identifier() != null ? request.identifier().trim() : "";
        if (rawIdentifier.isEmpty()) {
            throw new UnauthorizedException("Invalid credentials");
        }

        User user = resolveUserByIdentifier(rawIdentifier)
                .orElseThrow(() -> new UnauthorizedException("Invalid credentials"));

        if (user.getStatus() != null && !"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw new UnauthorizedException("User account is inactive. Please contact your school administrator.");
        }

        String storedHash = user.getPasswordHash();
        if (storedHash == null || storedHash.isBlank() || !PASSWORD_ENCODER.matches(request.password(), storedHash)) {
            throw new UnauthorizedException("Invalid credentials");
        }

        return buildLoginVerifyResponse(user, deviceInfo);
    }

    private java.util.Optional<User> resolveUserByIdentifier(String identifier) {
        if (identifier.contains("@")) {
            return userRepository.findByEmailIgnoreCase(identifier);
        }
        String digits = identifier.replaceAll("[\\s\\-()+]", "");
        if (digits.matches("^\\d{10,15}$")) {
            var direct = userRepository.findByPhone(digits);
            if (direct.isPresent()) {
                return direct;
            }
            if (digits.length() > 10 && digits.startsWith("91")) {
                var stripped = userRepository.findByPhone(digits.substring(digits.length() - 10));
                if (stripped.isPresent()) {
                    return stripped;
                }
            }
            var exactRaw = userRepository.findByPhone(identifier);
            if (exactRaw.isPresent()) {
                return exactRaw;
            }
        }
        var byUsername = userRepository.findByUsernameIgnoreCase(identifier);
        if (byUsername.isPresent()) {
            return byUsername;
        }
        return userRepository.findByEmailIgnoreCase(identifier);
    }

    private LoginVerifyResponse buildLoginVerifyResponse(User user, String deviceInfo) {

        List<UserRoleMapping> userRoles = userRoleMappingRepository.findByUserIdAndIsActiveTrue(user.getId());
        List<String> roleNames = new ArrayList<>(userRoles.stream().map(r -> extractRoleEnum(r).name()).distinct().toList());
        if (roleNames.isEmpty()) {
            boolean isParent = !studentParentRepository.findByIdParentUserId(user.getId()).isEmpty();
            boolean isStudent = !studentRepository.findByUserId(user.getId()).isEmpty();
            if (isParent) {
                roleNames.add("PARENT");
            } else if (isStudent) {
                roleNames.add("STUDENT");
            } else {
                throw new UnauthorizedException(
                        "No active role or school is assigned to this account. Please contact your school administrator."
                );
            }
        }

        String primaryRole = determinePrimaryRole(roleNames);
        List<UserSchoolResponse> schools = new ArrayList<>(userRoles.stream()
                .filter(r -> r.getSchoolId() != null)
                .map(this::toSchoolResponse)
                .distinct()
                .toList());

        List<StudentSummaryDto> students = new ArrayList<>();
        boolean requiresStudentSelection = false;

        if (roleNames.contains("PARENT")) {
            List<StudentParent> parents = studentParentRepository.findByIdParentUserId(user.getId());
            for (StudentParent sp : parents) {
                Student s = sp.getStudent();
                if (s != null) {
                    String className = s.getSchoolClass() != null ? s.getSchoolClass().getName() : "General";
                    Long schoolId = s.getSchool() != null ? s.getSchool().getId() : null;
                    String schoolName = s.getSchool() != null ? s.getSchool().getName() : "Greenwood Academy";
                    String parentName = (s.getFatherName() != null && !s.getFatherName().isBlank())
                            ? s.getFatherName().trim()
                            : ((s.getGuardianName() != null && !s.getGuardianName().isBlank())
                                    ? s.getGuardianName().trim()
                                    : ((s.getMotherName() != null && !s.getMotherName().isBlank())
                                            ? s.getMotherName().trim()
                                            : (user.getName() != null && !user.getName().toLowerCase().contains("michael")
                                                    ? user.getName()
                                                    : s.getName() + "'s Parent")));
                    String relation = (s.getGuardianRelation() != null && !s.getGuardianRelation().isBlank())
                            ? s.getGuardianRelation().trim()
                            : (sp.getRelation() != null && !sp.getRelation().isBlank() ? sp.getRelation().trim() : "Guardian");
                    students.add(new StudentSummaryDto(s.getId(), s.getName(), s.getAdmissionNo(), className, schoolId, schoolName, parentName, relation));

                    if (s.getSchool() != null) {
                        ensureUserRoleMapping(user, s.getSchool().getId(), "role_parent_global");
                        if (schools.stream().noneMatch(sch -> sch.schoolId().equals(s.getSchool().getId()))) {
                            schools.add(toSchoolResponse(s.getSchool(), "PARENT", true));
                        }
                    }
                }
            }
            if (students.size() > 1) {
                requiresStudentSelection = true;
            }
        } else if (roleNames.contains("STUDENT")) {
            List<Student> studentRecords = studentRepository.findByUserId(user.getId());
            for (Student s : studentRecords) {
                String className = s.getSchoolClass() != null ? s.getSchoolClass().getName() : "General";
                Long schoolId = s.getSchool() != null ? s.getSchool().getId() : null;
                String schoolName = s.getSchool() != null ? s.getSchool().getName() : "Greenwood Academy";
                students.add(new StudentSummaryDto(s.getId(), s.getName(), s.getAdmissionNo(), className, schoolId, schoolName));

                if (s.getSchool() != null) {
                    ensureUserRoleMapping(user, s.getSchool().getId(), "role_student_global");
                    if (schools.stream().noneMatch(sch -> sch.schoolId().equals(s.getSchool().getId()))) {
                        schools.add(toSchoolResponse(s.getSchool(), "STUDENT", true));
                    }
                }
            }
            if (students.size() > 1) {
                requiresStudentSelection = true;
            }
        }

        boolean requiresSchoolSelection = schools.size() > 1 && !roleNames.contains("SUPER_ADMIN");

        String accessToken = null;
        String refreshToken = null;
        Long targetSchoolId = null;

        if (!requiresSchoolSelection) {
            targetSchoolId = !schools.isEmpty() ? schools.get(0).schoolId() : null;
            if (targetSchoolId == null && !students.isEmpty()) {
                targetSchoolId = students.get(0).schoolId();
            }

            UserRole targetRole = parseRole(primaryRole);
            for (UserRoleMapping usr : userRoles) {
                if (extractRoleEnum(usr).name().equals(primaryRole)) {
                    targetRole = extractRoleEnum(usr);
                    targetSchoolId = usr.getSchoolId();
                    break;
                }
            }
            accessToken = jwtUtil.generateAccessToken(user.getId(), targetSchoolId, targetRole);
            refreshToken = jwtUtil.generateRefreshToken(user.getId(), targetSchoolId, targetRole);

            AuthSession authSession = new AuthSession();
            authSession.setUser(user);
            if (targetSchoolId != null) {
                School school = schoolRepository.findById(targetSchoolId).orElse(null);
                if (school != null) {
                    if ("SUSPENDED".equalsIgnoreCase(school.getStatus())) {
                        throw new UnauthorizedException("SCHOOL_SUSPENDED");
                    }
                    authSession.setSchool(school);
                }
            }
            authSession.setAccessToken(accessToken);
            authSession.setRefreshToken(refreshToken);
            authSessionRepository.save(authSession);
        }

        List<PermissionContextDto> permissions;
        if ("SUPER_ADMIN".equalsIgnoreCase(primaryRole) || "SUPERADMIN".equalsIgnoreCase(primaryRole)) {
            permissions = List.of(new PermissionContextDto("ALL", "GLOBAL"));
        } else if (targetSchoolId != null) {
            permissions = authorizationService.getEffectivePermissions(targetSchoolId, user.getId())
                    .stream()
                    .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                    .toList();
            if (permissions.isEmpty()) {
                if ("PARENT".equalsIgnoreCase(primaryRole)) {
                    permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_parent_global")
                            .stream()
                            .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                            .toList();
                } else if ("STUDENT".equalsIgnoreCase(primaryRole)) {
                    permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_student_global")
                            .stream()
                            .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                            .toList();
                }
            }
        } else {
            if ("PARENT".equalsIgnoreCase(primaryRole)) {
                permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_parent_global")
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            } else if ("STUDENT".equalsIgnoreCase(primaryRole)) {
                permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_student_global")
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            } else {
                permissions = List.of();
            }
        }

        RoleArchetype personaArchetype = switch (primaryRole.toUpperCase()) {
            case "SUPER_ADMIN", "SUPERADMIN" -> RoleArchetype.SUPER_ADMIN;
            case "ADMIN" -> RoleArchetype.SCHOOL_ADMIN;
            case "PARENT" -> RoleArchetype.PARENT;
            case "STUDENT" -> RoleArchetype.STUDENT;
            default -> RoleArchetype.STAFF;
        };

        String resolvedUserName = user.getName();
        if ("PARENT".equalsIgnoreCase(primaryRole) && (resolvedUserName == null || resolvedUserName.toLowerCase().contains("michael") || "Parent".equalsIgnoreCase(resolvedUserName))) {
            if (!students.isEmpty() && students.get(0).parentName() != null && !students.get(0).parentName().isBlank()) {
                resolvedUserName = students.get(0).parentName();
            } else {
                resolvedUserName = "Parent";
            }
        }

        return new LoginVerifyResponse(
                user.getId(),
                user.getPhone(),
                user.getName(),
                user.getEmail(),
                primaryRole,
                roleNames,
                schools,
                requiresSchoolSelection,
                requiresStudentSelection,
                students,
                accessToken,
                refreshToken,
                permissions,
                List.of(new PersonaDto(primaryRole, primaryRole, personaArchetype)),
                new PersonaDto(primaryRole, primaryRole, personaArchetype)
        );
    }

    private String determinePrimaryRole(List<String> roles) {
        if (roles.contains("SUPER_ADMIN")) return "SUPER_ADMIN";
        if (roles.contains("ADMIN")) return "ADMIN";
        if (roles.contains("TEACHER")) return "TEACHER";
        if (roles.contains("PARENT")) return "PARENT";
        if (roles.contains("STUDENT")) return "STUDENT";
        return roles.isEmpty() ? "STUDENT" : roles.get(0);
    }

    // ──────────────────────────────────────────────
    // SCHOOLS & SELECT
    // ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<UserSchoolResponse> getUserSchools(Long userId) {
        if (!userRepository.existsById(userId)) {
            throw new ResourceNotFoundException("User not found for id " + userId);
        }

        return userRoleMappingRepository.findByUserIdAndIsActiveTrue(userId)
                .stream()
                .filter(r -> r.getSchoolId() != null)
                .map(this::toSchoolResponse)
                .toList();
    }

    @Transactional
    public AuthTokenResponse selectSchool(Long userId, Long schoolId, String deviceInfo) {
        return selectSchool(userId, schoolId, null, deviceInfo);
    }

    @Transactional
    public AuthTokenResponse selectSchool(Long userId, Long schoolId, String requestedRole, String deviceInfo) {
        UserRoleMapping userSchoolRole = userRoleMappingRepository
                .findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, userId).stream()
                .filter(mapping -> requestedRole == null || requestedRole.isBlank()
                        || (mapping.getRole() != null && mapping.getRole().isActive()
                        && (mapping.getRole().getId().equalsIgnoreCase(requestedRole)
                        || extractRoleEnum(mapping).name().equalsIgnoreCase(requestedRole))))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Active school membership not found for userId " + userId + " and schoolId " + schoolId
                ));

        School school = schoolRepository.findById(userSchoolRole.getSchoolId())
                .orElseThrow(() -> new ResourceNotFoundException("School not found: " + userSchoolRole.getSchoolId()));

        if ("SUSPENDED".equalsIgnoreCase(school.getStatus())) {
            throw new UnauthorizedException("SCHOOL_SUSPENDED");
        }

        String accessToken = jwtUtil.generateAccessToken(userId, schoolId, extractRoleEnum(userSchoolRole));
        String refreshToken = jwtUtil.generateRefreshToken(userId, schoolId, extractRoleEnum(userSchoolRole));

        AuthSession authSession = new AuthSession();
        authSession.setUser(userSchoolRole.getUser());
        authSession.setSchool(school);
        authSession.setAccessToken(accessToken);
        authSession.setRefreshToken(refreshToken);
        authSession.setDeviceInfo(deviceInfo != null ? deviceInfo : null);
        authSessionRepository.save(authSession);

        List<PermissionContextDto> permissions;
        if ("SUPER_ADMIN".equalsIgnoreCase(extractRoleEnum(userSchoolRole).name()) || "SUPERADMIN".equalsIgnoreCase(extractRoleEnum(userSchoolRole).name())) {
            permissions = List.of(new PermissionContextDto("ALL", "GLOBAL"));
        } else {
            permissions = authorizationService.getEffectivePermissions(schoolId, userId)
                    .stream()
                    .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                    .toList();
        }

        RoleArchetype personaArchetype = switch (extractRoleEnum(userSchoolRole)) {
            case SUPER_ADMIN -> RoleArchetype.SUPER_ADMIN;
            case ADMIN -> RoleArchetype.SCHOOL_ADMIN;
            case PARENT -> RoleArchetype.PARENT;
            case STUDENT -> RoleArchetype.STUDENT;
            default -> RoleArchetype.STAFF;
        };
        PersonaDto persona = new PersonaDto(extractRoleEnum(userSchoolRole).name(), extractRoleEnum(userSchoolRole).name(), personaArchetype);

        return new AuthTokenResponse(
                userId,
                schoolId,
                null,   // not a student login
                userSchoolRole.getUser().getName() != null ? userSchoolRole.getUser().getName() : "",
                extractRoleEnum(userSchoolRole).name(),
                accessToken,
                refreshToken,
                permissions,
                List.of(persona),
                persona
        );
    }
    // ──────────────────────────────────────────────
    // REGISTER USER TO SCHOOL
    // ──────────────────────────────────────────────

    @Transactional
    public AuthUserResponse registerUserToSchool(RegisterUserRequest request) {
        UserRole role = parseRole(request.role());

        School school = schoolRepository.findById(request.schoolId())
                .orElseThrow(() -> new ResourceNotFoundException("School not found for id " + request.schoolId()));

        // Find or create user
        User user = userRepository.findByPhone(request.phone())
                .orElseGet(() -> {
                    User newUser = newUser(request.phone());
                    newUser.setName(request.name());
                    newUser.setEmail(request.email());
                    if (request.password() != null && !request.password().isBlank()) {
                        newUser.setPasswordHash(PASSWORD_ENCODER.encode(request.password()));
                        newUser.setPasswordUpdatedAt(java.time.LocalDateTime.now());
                    }
                    return userRepository.save(newUser);
                });

        // Check if role assignment already exists
        String roleId = "role_teacher_global";
        if (role == UserRole.ADMIN) {
            roleId = "role_school_admin_global";
        }
        final String finalRoleId = roleId;

        if (userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(school.getId(), user.getId())
                .stream().anyMatch(m -> finalRoleId.equals(m.getRole().getId()))) {
            throw new BadRequestException(
                    "User already has role " + role.name() + " in school " + school.getName()
            );
        }

        // Assign role
        com.school.erp.entity.auth.Role roleEntity = new com.school.erp.entity.auth.Role();
        roleEntity.setId(finalRoleId);
        
        UserRoleMapping newMapping = new UserRoleMapping();
        newMapping.setSchoolId(school.getId());
        newMapping.setUser(user);
        newMapping.setRole(roleEntity);
        newMapping.setActive(true);
        userRoleMappingRepository.save(newMapping);

        return toUserResponse(user, false);
    }

    // ──────────────────────────────────────────────
    // REGISTER STUDENT (User + Role + Student Record)
    // ──────────────────────────────────────────────

    @Transactional
    public AuthUserResponse registerStudent(RegisterStudentRequest request) {
        School school = schoolRepository.findById(request.schoolId())
                .orElseThrow(() -> new ResourceNotFoundException("School not found for id " + request.schoolId()));

        // Find or create user
        User user = userRepository.findByPhone(request.phone())
                .orElseGet(() -> {
                    User newUser = newUser(request.phone());
                    newUser.setName(request.name());
                    newUser.setEmail(request.email());
                    return userRepository.save(newUser);
                });

        // Assign STUDENT role if not already assigned
        if (userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(school.getId(), user.getId())
                .stream().noneMatch(m -> "role_student_global".equals(m.getRole().getId()))) {
            com.school.erp.entity.auth.Role roleEntity = new com.school.erp.entity.auth.Role();
            roleEntity.setId("role_student_global");
            UserRoleMapping newMapping = new UserRoleMapping();
            newMapping.setSchoolId(school.getId());
            newMapping.setUser(user);
            newMapping.setRole(roleEntity);
            newMapping.setActive(true);
            userRoleMappingRepository.save(newMapping);
        }

        // Create Student record
        Student student = new Student();
        student.setUserId(user.getId());
        student.setName(request.name() != null ? request.name() : user.getName());
        student.setAdmissionNo(request.admissionNo() != null ? request.admissionNo() : generateAdmissionNo());
        student.setRollNumber(request.rollNumber());
        student.setSchool(school);
        student.setSectionId(request.sectionId());
        student.setAcademicYearId(request.academicYearId());
        student.setStatus("ACTIVE");
        student.setAdmissionDate(request.admissionDate() != null ? request.admissionDate() : LocalDate.now());

        // Set class via SchoolClass reference
        SchoolClass schoolClass = new SchoolClass();
        schoolClass.setId(request.classId());
        student.setSchoolClass(schoolClass);

        studentRepository.save(student);

        return toUserResponse(user, false);
    }

    // ──────────────────────────────────────────────
    // LOGOUT
    // ──────────────────────────────────────────────

    @Transactional
    public void logout(String accessToken) {
        authSessionRepository.deleteByAccessToken(accessToken);
    }

    // ──────────────────────────────────────────────
    // REFRESH TOKEN
    // ──────────────────────────────────────────────

    @Transactional
    public AuthTokenResponse refreshToken(String refreshToken) {
        // Validate the refresh token
        if (!jwtUtil.isValidRefreshToken(refreshToken)) {
            throw new UnauthorizedException("Invalid or expired refresh token");
        }

        AuthSession session = authSessionRepository.findByRefreshToken(refreshToken)
                .orElseThrow(() -> new UnauthorizedException("Refresh token not found — session may have been logged out"));

        User user = session.getUser();
        School school = session.getSchool();

        // Extract original role from refresh token
        UserRole tokenRole = jwtUtil.parseRefreshTokenRole(refreshToken);
        if (tokenRole == null) {
            tokenRole = UserRole.STUDENT;
        }

        // 1. Resolve school if missing from session
        if (school == null) {
            Long claimedSchoolId = jwtUtil.parseRefreshTokenSchoolId(refreshToken);
            if (claimedSchoolId != null) {
                school = schoolRepository.findById(claimedSchoolId).orElse(null);
            }
        }

        if (school == null) {
            List<UserRoleMapping> activeUserMappings = userRoleMappingRepository.findByUserIdAndIsActiveTrue(user.getId());
            if (!activeUserMappings.isEmpty() && activeUserMappings.get(0).getSchoolId() != null) {
                school = schoolRepository.findById(activeUserMappings.get(0).getSchoolId()).orElse(null);
            }
        }

        List<Student> studentRecords = studentRepository.findByUserId(user.getId());
        List<StudentParent> parentRecords = studentParentRepository.findByIdParentUserId(user.getId());

        // Auto-correct role if token was defaulted to STUDENT but user is actually only a PARENT
        if (tokenRole == UserRole.STUDENT && studentRecords.isEmpty() && !parentRecords.isEmpty()) {
            tokenRole = UserRole.PARENT;
        }

        if (school == null) {
            if (!studentRecords.isEmpty() && studentRecords.get(0).getSchool() != null) {
                school = studentRecords.get(0).getSchool();
            } else if (!parentRecords.isEmpty() && parentRecords.get(0).getStudent() != null && parentRecords.get(0).getStudent().getSchool() != null) {
                school = parentRecords.get(0).getStudent().getSchool();
            }
        }

        if (school != null && session.getSchool() == null) {
            session.setSchool(school);
        }

        Long targetSchoolId = school != null ? school.getId() : null;

        // Ensure role mappings exist for parent or student
        if (targetSchoolId != null) {
            if (tokenRole == UserRole.PARENT) {
                ensureUserRoleMapping(user, targetSchoolId, "role_parent_global");
            } else if (tokenRole == UserRole.STUDENT) {
                ensureUserRoleMapping(user, targetSchoolId, "role_student_global");
            }
        }

        String roleName = tokenRole.name();
        RoleArchetype personaArchetype;
        Long studentId = null;
        List<PermissionContextDto> permissions;

        if (tokenRole == UserRole.SUPER_ADMIN) {
            personaArchetype = RoleArchetype.SUPER_ADMIN;
            permissions = List.of(new PermissionContextDto("ALL", "GLOBAL"));
        } else if (tokenRole == UserRole.STUDENT) {
            personaArchetype = RoleArchetype.STUDENT;
            if (!studentRecords.isEmpty()) {
                studentId = studentRecords.get(0).getId();
            }
            if (targetSchoolId != null) {
                permissions = authorizationService.getEffectivePermissions(targetSchoolId, user.getId())
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            } else {
                permissions = List.of();
            }
            if (permissions.isEmpty()) {
                permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_student_global")
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            }
        } else if (tokenRole == UserRole.PARENT) {
            personaArchetype = RoleArchetype.PARENT;
            if (!parentRecords.isEmpty() && parentRecords.get(0).getStudent() != null) {
                studentId = parentRecords.get(0).getStudent().getId();
            }
            if (targetSchoolId != null) {
                permissions = authorizationService.getEffectivePermissions(targetSchoolId, user.getId())
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            } else {
                permissions = List.of();
            }
            if (permissions.isEmpty()) {
                permissions = rolePermissionRepository.findBySchoolIdAndRoleId(null, "role_parent_global")
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            }
        } else {
            List<UserRoleMapping> activeRoles = targetSchoolId != null
                    ? userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(targetSchoolId, user.getId())
                    : userRoleMappingRepository.findByUserIdAndIsActiveTrue(user.getId());

            final UserRole finalTokenRole = tokenRole;
            UserRoleMapping userSchoolRole = activeRoles.stream()
                    .filter(m -> extractRoleEnum(m) == finalTokenRole)
                    .findFirst()
                    .orElseGet(() -> activeRoles.stream().findFirst()
                            .orElseThrow(() -> new UnauthorizedException("User no longer has active access to this school")));

            UserRole effectiveRole = extractRoleEnum(userSchoolRole);
            roleName = effectiveRole.name();
            tokenRole = effectiveRole;
            personaArchetype = userSchoolRole.getRole() != null ? userSchoolRole.getRole().getArchetype() : RoleArchetype.STAFF;

            if (targetSchoolId != null) {
                permissions = authorizationService.getEffectivePermissions(targetSchoolId, user.getId())
                        .stream()
                        .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                        .toList();
            } else {
                permissions = List.of();
            }
        }

        // Generate new tokens
        String newAccessToken = jwtUtil.generateAccessToken(user.getId(), targetSchoolId, tokenRole);
        String newRefreshToken = jwtUtil.generateRefreshToken(user.getId(), targetSchoolId, tokenRole);

        // Update session
        session.setAccessToken(newAccessToken);
        session.setRefreshToken(newRefreshToken);
        authSessionRepository.save(session);

        PersonaDto persona = new PersonaDto(roleName, roleName, personaArchetype);

        return new AuthTokenResponse(
                user.getId(),
                targetSchoolId,
                studentId,
                user.getName() != null ? user.getName() : "",
                roleName,
                newAccessToken,
                newRefreshToken,
                permissions,
                List.of(persona),
                persona
        );
    }

    // ──────────────────────────────────────────────
    // SWITCH PERSONA
    // ──────────────────────────────────────────────

    @Transactional
    public AuthTokenResponse switchPersona(String roleId, String deviceInfo) {
        // Find current authenticated session context
        com.school.erp.security.AuthenticatedUser authUser = com.school.erp.security.AuthContextHolder.get();
        if (authUser == null) {
            throw new UnauthorizedException("User not authenticated");
        }

        List<UserRoleMapping> activeRoles = userRoleMappingRepository
                .findBySchoolIdAndUserIdAndIsActiveTrue(authUser.schoolId(), authUser.userId());

        if (activeRoles.isEmpty()) {
            throw new UnauthorizedException("Active school membership not found");
        }

        // Validate that user actually possesses the requested role
        UserRole targetRole = parseRole(roleId);
        UserRoleMapping targetMapping = activeRoles.stream()
                .filter(m -> (m.getRole() != null && m.getRole().getId().equalsIgnoreCase(roleId))
                        || extractRoleEnum(m) == targetRole)
                .findFirst()
                .orElseThrow(() -> new UnauthorizedException("User does not have active role: " + roleId + " in this school"));

        String newAccessToken = jwtUtil.generateAccessToken(authUser.userId(), authUser.schoolId(), targetRole);
        String newRefreshToken = jwtUtil.generateRefreshToken(authUser.userId(), authUser.schoolId(), targetRole);

        List<PermissionContextDto> permissions;
        if (targetRole == UserRole.SUPER_ADMIN) {
            permissions = List.of(new PermissionContextDto("ALL", "GLOBAL"));
        } else {
            permissions = authorizationService.getEffectivePermissions(authUser.schoolId(), authUser.userId())
                    .stream()
                    .map(rp -> new PermissionContextDto(rp.getPermission().getPermissionKey(), rp.getScopeType()))
                    .toList();
        }

        RoleArchetype personaArchetype = targetMapping.getRole() != null ? targetMapping.getRole().getArchetype() : RoleArchetype.STAFF;
        PersonaDto persona = new PersonaDto(roleId, roleId, personaArchetype);

        Long studentId = null;
        if (targetRole == UserRole.STUDENT) {
            List<Student> students = studentRepository.findByUserId(authUser.userId());
            if (!students.isEmpty()) {
                studentId = students.get(0).getId();
            }
        } else if (targetRole == UserRole.PARENT) {
            List<StudentParent> parents = studentParentRepository.findByIdParentUserId(authUser.userId());
            if (!parents.isEmpty() && parents.get(0).getStudent() != null) {
                studentId = parents.get(0).getStudent().getId();
            }
        }

        return new AuthTokenResponse(
                authUser.userId(),
                authUser.schoolId(),
                studentId,
                targetMapping.getUser().getName() != null ? targetMapping.getUser().getName() : "",
                roleId,
                newAccessToken,
                newRefreshToken,
                permissions,
                List.of(persona),
                persona
        );
    }

    // ──────────────────────────────────────────────
    // GET CURRENT USER (for /auth/me)
    // ──────────────────────────────────────────────

    @Transactional(readOnly = true)
    public AuthUserResponse getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found for id " + userId));
        return toUserResponse(user, false);
    }

    @Transactional(readOnly = true)
    public AccountCredentialsResponse getAccountCredentials(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found for id " + userId));

        List<String> roles = userRoleMappingRepository.findByUserIdAndIsActiveTrue(userId).stream()
                .map(r -> extractRoleEnum(r).name())
                .distinct()
                .toList();

        String admissionNo = studentRepository.findByUserId(userId).stream()
                .map(Student::getAdmissionNo)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);

        boolean hasPassword = user.getPasswordHash() != null && !user.getPasswordHash().isBlank();
        return new AccountCredentialsResponse(
                user.getId(),
                user.getName(),
                user.getUsername(),
                user.getEmail(),
                user.getPhone(),
                admissionNo,
                hasPassword,
                user.getPasswordUpdatedAt(),
                roles
        );
    }

    @Transactional
    public AccountCredentialsResponse updateUsername(Long userId, String rawUsername) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found for id " + userId));
        String cleaned = rawUsername == null ? "" : rawUsername.trim();
        if (cleaned.isEmpty()) {
            throw new BadRequestException("Username cannot be empty");
        }
        if (userRepository.existsByUsernameIgnoreCaseAndIdNot(cleaned, userId)) {
            throw new BadRequestException("Username is already taken");
        }
        user.setUsername(cleaned);
        userRepository.save(user);
        return getAccountCredentials(userId);
    }

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found for id " + userId));
        if (user.getPasswordHash() == null || user.getPasswordHash().isBlank()
                || !PASSWORD_ENCODER.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Current password is incorrect");
        }
        user.setPasswordHash(PASSWORD_ENCODER.encode(request.newPassword()));
        user.setPasswordUpdatedAt(java.time.LocalDateTime.now());
        userRepository.save(user);
    }

    // ──────────────────────────────────────────────
    // HELPERS
    // ──────────────────────────────────────────────

    private User newUser(String phone) {
        User user = new User();
        user.setPhone(phone);
        user.setStatus("ACTIVE");
        return user;
    }

    private AuthUserResponse toUserResponse(User user, boolean newlyCreated) {
        List<UserSchoolResponse> schools = userRoleMappingRepository
                .findByUserIdAndIsActiveTrue(user.getId())
                .stream()
                .filter(r -> r.getSchoolId() != null)
                .map(this::toSchoolResponse)
                .toList();

        return new AuthUserResponse(
                user.getId(),
                user.getPhone(),
                user.getName(),
                user.getEmail(),
                user.getStatus(),
                newlyCreated,
                schools
        );
    }

    
    private UserRole extractRoleEnum(UserRoleMapping mapping) {
        if (mapping.getRole() == null) return UserRole.STUDENT;
        RoleArchetype archetype = mapping.getRole().getArchetype();
        if (archetype == RoleArchetype.SUPER_ADMIN) return UserRole.SUPER_ADMIN;
        if (archetype == RoleArchetype.SCHOOL_ADMIN) return UserRole.ADMIN;
        if (archetype == RoleArchetype.PARENT) return UserRole.PARENT;
        if (archetype == RoleArchetype.STAFF) {
            String roleId = mapping.getRole().getId();
            String roleName = mapping.getRole().getName();
            if ((roleId != null && roleId.toLowerCase().contains("teacher")) ||
                (roleName != null && roleName.equalsIgnoreCase("teacher"))) {
                return UserRole.TEACHER;
            }
            return UserRole.STAFF;
        }
        return UserRole.STUDENT;
    }
    
    private UserSchoolResponse toSchoolResponse(UserRoleMapping mapping) {
        School school = schoolRepository.findById(mapping.getSchoolId())
            .orElseThrow(() -> new ResourceNotFoundException("School not found: " + mapping.getSchoolId()));
        return new UserSchoolResponse(
                school.getId(),
                school.getName(),
                school.getCode(),
                extractRoleEnum(mapping).name(),
                mapping.isActive() ? "ACTIVE" : "INACTIVE",
                school.getStatus()
        );
    }

    private UserSchoolResponse toSchoolResponse(School school, String roleName, boolean isActive) {
        return new UserSchoolResponse(
                school.getId(),
                school.getName(),
                school.getCode(),
                roleName,
                isActive ? "ACTIVE" : "INACTIVE",
                school.getStatus()
        );
    }

    private void ensureUserRoleMapping(User user, Long schoolId, String roleId) {
        if (schoolId == null || user == null || roleId == null) return;
        boolean exists = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, user.getId())
                .stream().anyMatch(m -> roleId.equalsIgnoreCase(m.getRole().getId()));
        if (!exists) {
            com.school.erp.entity.auth.Role roleEntity = new com.school.erp.entity.auth.Role();
            roleEntity.setId(roleId);
            UserRoleMapping newMapping = new UserRoleMapping();
            newMapping.setSchoolId(schoolId);
            newMapping.setUser(user);
            newMapping.setRole(roleEntity);
            newMapping.setActive(true);
            userRoleMappingRepository.save(newMapping);
        }
    }


    private UserRole parseRole(String roleName) {
        try {
            return UserRole.valueOf(roleName.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid role: " + roleName
                    + ". Valid roles: SUPER_ADMIN, ADMIN, TEACHER, STUDENT, PARENT, STAFF");
        }
    }

    private String generateAdmissionNo() {
        return "ADM-" + System.currentTimeMillis();
    }
}
