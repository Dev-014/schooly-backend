package com.school.erp.service.hr;

import com.school.erp.dto.staff.StaffRequest;
import com.school.erp.dto.staff.StaffResponse;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.hr.StaffPayrollDetails;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.hr.StaffPayrollDetailsRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserSchoolRole;
import com.school.erp.entity.auth.Role;
import com.school.erp.entity.auth.UserRoleMapping;
import com.school.erp.repository.auth.RoleRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.entity.academic.ClassTeacherAssignment;
import com.school.erp.repository.academic.ClassTeacherAssignmentRepository;
import com.school.erp.repository.auth.UserSchoolRoleRepository;
import com.school.erp.service.auth.RoleSyncService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class StaffService {

    private final StaffRepository staffRepository;
    private final SchoolRepository schoolRepository;
    private final UserRepository userRepository;
    private final AuthContextService authContextService;
    private final ClassTeacherAssignmentRepository classTeacherAssignmentRepository;
    private final UserSchoolRoleRepository userSchoolRoleRepository;
    private final RoleSyncService roleSyncService;
    private final RoleRepository roleRepository;
    private final UserRoleMappingRepository userRoleMappingRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.school.erp.repository.hr.SchoolDepartmentRepository departmentRepository;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.school.erp.repository.hr.SchoolDesignationRepository designationRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private StaffPayrollDetailsRepository staffPayrollDetailsRepository;

    private static final BCryptPasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder();

    public StaffService(
            StaffRepository staffRepository,
            SchoolRepository schoolRepository,
            UserRepository userRepository,
            AuthContextService authContextService,
            ClassTeacherAssignmentRepository classTeacherAssignmentRepository,
            UserSchoolRoleRepository userSchoolRoleRepository,
            RoleSyncService roleSyncService,
            RoleRepository roleRepository,
            UserRoleMappingRepository userRoleMappingRepository
    ) {
        this.staffRepository = staffRepository;
        this.schoolRepository = schoolRepository;
        this.userRepository = userRepository;
        this.authContextService = authContextService;
        this.classTeacherAssignmentRepository = classTeacherAssignmentRepository;
        this.userSchoolRoleRepository = userSchoolRoleRepository;
        this.roleSyncService = roleSyncService;
        this.roleRepository = roleRepository;
        this.userRoleMappingRepository = userRoleMappingRepository;
    }

    public List<StaffResponse> getAllStaff(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        return mapStaff(effectiveSchoolId, staffRepository.findBySchoolId(effectiveSchoolId));
    }

    public org.springframework.data.domain.Page<StaffResponse> searchStaff(Long schoolId, String search, String department, String role, String status, org.springframework.data.domain.Pageable pageable) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        String term = search == null ? "" : search.strip().toLowerCase(java.util.Locale.ROOT);
        String dept = department == null ? "" : department.strip().toLowerCase(java.util.Locale.ROOT);
        String roleName = role == null ? "" : role.strip().toLowerCase(java.util.Locale.ROOT);
        String staffStatus = status == null ? "" : status.strip().toUpperCase(java.util.Locale.ROOT);
        org.springframework.data.jpa.domain.Specification<Staff> specification = (root, query, cb) -> {
            java.util.List<jakarta.persistence.criteria.Predicate> filters = new java.util.ArrayList<>();
            filters.add(cb.equal(root.get("school").get("id"), effectiveSchoolId));
            if (!staffStatus.isBlank()) filters.add(cb.equal(cb.upper(root.get("status")), staffStatus));
            if (!dept.isBlank()) {
                var departments = query.subquery(Long.class);
                var departmentRoot = departments.from(com.school.erp.entity.hr.SchoolDepartment.class);
                departments.select(departmentRoot.get("id")).where(cb.equal(departmentRoot.get("school").get("id"), effectiveSchoolId), cb.equal(cb.lower(departmentRoot.get("name")), dept));
                filters.add(cb.or(cb.equal(cb.lower(root.get("department")), dept), root.get("departmentId").in(departments)));
            }
            if (!roleName.isBlank()) {
                var roles = query.subquery(Long.class);
                var mapping = roles.from(UserRoleMapping.class);
                roles.select(mapping.get("id")).where(cb.equal(mapping.get("schoolId"), effectiveSchoolId), cb.isTrue(mapping.get("isActive")), cb.equal(mapping.get("user").get("id"), root.get("userId")), cb.equal(cb.lower(mapping.get("role").get("name")), roleName));
                filters.add(cb.exists(roles));
            }
            if (!term.isBlank()) {
                String pattern = "%" + term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                java.util.List<jakarta.persistence.criteria.Predicate> matches = new java.util.ArrayList<>();
                for (String field : List.of("firstName", "lastName", "email", "phone", "staffCode", "biometricId", "department", "designation")) {
                    matches.add(cb.like(cb.lower(cb.coalesce(root.<String>get(field), "")), pattern, '\\'));
                }
                try { matches.add(cb.equal(root.get("id"), Long.valueOf(term))); } catch (NumberFormatException ignored) { }
                matches.add(cb.like(cb.lower(cb.concat(cb.concat(cb.coalesce(root.<String>get("firstName"), ""), " "), cb.coalesce(root.<String>get("lastName"), ""))), pattern, '\\'));
                var users = query.subquery(Long.class);
                var user = users.from(User.class);
                users.select(user.get("id")).where(cb.equal(user.get("id"), root.get("userId")), cb.or(
                        cb.like(cb.lower(cb.coalesce(user.<String>get("name"), "")), pattern, '\\'),
                        cb.like(cb.lower(cb.coalesce(user.<String>get("email"), "")), pattern, '\\'),
                        cb.like(cb.lower(cb.coalesce(user.<String>get("phone"), "")), pattern, '\\')));
                matches.add(cb.exists(users));
                filters.add(cb.or(matches.toArray(jakarta.persistence.criteria.Predicate[]::new)));
            }
            return cb.and(filters.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        var page = staffRepository.findAll(specification, pageable);
        List<StaffResponse> mapped = mapStaff(effectiveSchoolId, page.getContent());
        return new org.springframework.data.domain.PageImpl<>(mapped, pageable, page.getTotalElements());
    }

    private List<StaffResponse> mapStaff(Long effectiveSchoolId, List<Staff> staffList) {
        if (staffList.isEmpty()) {
            return List.of();
        }

        List<Long> userIds = staffList.stream()
                .map(Staff::getUserId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();

        Map<Long, List<String>> rolesMap = userIds.isEmpty()
                ? Map.of()
                : userRoleMappingRepository.findBySchoolIdAndUserIdInAndIsActiveTrue(effectiveSchoolId, userIds)
                        .stream()
                        .collect(Collectors.groupingBy(
                                mapping -> mapping.getUser().getId(),
                                Collectors.mapping(mapping -> mapping.getRole().getName(), Collectors.toList())
                        ));

        Map<Long, User> usersById = userIds.isEmpty()
                ? Map.of()
                : userRepository.findAllById(userIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u, (u1, u2) -> u1));

        java.util.Set<Long> managerIds = staffList.stream().map(Staff::getReportingManagerId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Staff> staffById = staffList.stream()
                .collect(Collectors.toMap(Staff::getId, s -> s, (s1, s2) -> s1));
        managerIds.removeAll(staffById.keySet());
        if (!managerIds.isEmpty()) staffRepository.findByIdInAndSchoolId(managerIds, effectiveSchoolId).forEach(manager -> staffById.put(manager.getId(), manager));
        var departmentIds = staffList.stream().map(Staff::getDepartmentId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        var designationIds = staffList.stream().map(Staff::getDesignationId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> departments = departmentRepository == null || departmentIds.isEmpty() ? Map.of() : departmentRepository.findBySchoolIdAndIdIn(effectiveSchoolId, departmentIds).stream().collect(Collectors.toMap(com.school.erp.entity.hr.SchoolDepartment::getId, com.school.erp.entity.hr.SchoolDepartment::getName));
        Map<Long, String> designations = designationRepository == null || designationIds.isEmpty() ? Map.of() : designationRepository.findBySchoolIdAndIdIn(effectiveSchoolId, designationIds).stream().collect(Collectors.toMap(com.school.erp.entity.hr.SchoolDesignation::getId, com.school.erp.entity.hr.SchoolDesignation::getName));

        Map<Long, String> assignmentMap = classTeacherAssignmentRepository.findBySchoolIdAndStaffIdInAndStatus(effectiveSchoolId, staffList.stream().map(Staff::getId).toList(), "ACTIVE").stream()
                .collect(Collectors.toMap(
                        a -> a.getStaff().getId(),
                        a -> {
                            String name = a.getSchoolClass().getName();
                            if (a.getSection() != null) {
                                name += " - " + a.getSection().getName();
                            }
                            return name;
                        },
                        (v1, v2) -> v1
                ));

        return staffList.stream()
                .map(staff -> toResponse(
                        staff,
                        assignmentMap.get(staff.getId()),
                        staff.getUserId() != null ? rolesMap.getOrDefault(staff.getUserId(), List.of()) : List.of(),
                        usersById,
                        staffById,
                        departments,
                        designations
                ))
                .toList();
    }

    public com.school.erp.dto.staff.StaffStatsResponse getStaffStats(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<Staff> staffList = staffRepository.findBySchoolId(effectiveSchoolId);

        long total = staffList.size();
        long present = staffList.stream().filter(s -> "ACTIVE".equalsIgnoreCase(s.getStatus())).count();
        long onLeave = staffList.stream().filter(s -> "ON_LEAVE".equalsIgnoreCase(s.getStatus())).count();
        long departments = staffList.stream().map(Staff::getDepartmentId).filter(java.util.Objects::nonNull).distinct().count();

        return new com.school.erp.dto.staff.StaffStatsResponse(total, present, onLeave, departments);
    }

    public StaffResponse getStaffById(Long id, Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        Staff staff = findStaff(id, effectiveSchoolId);
        String assignment = classTeacherAssignmentRepository.findBySchoolIdAndStaffIdAndStatus(effectiveSchoolId, staff.getId(), "ACTIVE").stream()
                .map(a -> {
                    String name = a.getSchoolClass().getName();
                    if (a.getSection() != null) {
                        name += " - " + a.getSection().getName();
                    }
                    return name;
                })
                .findFirst()
                .orElse(null);
                
        List<String> roles = List.of();
        if (staff.getUserId() != null) {
            roles = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(effectiveSchoolId, staff.getUserId())
                    .stream()
                    .map(mapping -> mapping.getRole().getName())
                    .toList();
        }
        return toResponse(staff, assignment, roles);
    }

    @Transactional
    public StaffResponse createStaff(StaffRequest request) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(request.schoolId());
        
        Long userIdToUse = request.userId();
        String generatedPassword = null;
        School school = getSchool(effectiveSchoolId);

        String normalizedEmail = (request.email() != null && !request.email().isBlank()) ? request.email().trim() : null;
        if (userIdToUse == null) {
            if (request.phone() == null || request.phone().isBlank()) {
                throw new BadRequestException("Phone number is required to auto-generate login credentials");
            }
            // Find or create User
            User user = userRepository.findByPhone(request.phone()).orElse(null);
            if (user == null) {
                user = new User();
                user.setPhone(request.phone());
                user.setName(request.firstName() + (request.lastName() != null ? " " + request.lastName() : ""));
                user.setEmail(normalizedEmail);
                user.setStatus("INACTIVE".equalsIgnoreCase(request.status()) ? "INACTIVE" : "ACTIVE");
                generatedPassword = UUID.randomUUID().toString().substring(0, 8);
                user.setPasswordHash(PASSWORD_ENCODER.encode(generatedPassword));
                userRepository.save(user);
            } else {
                final Long existingUserId = user.getId();
                boolean duplicateByUser = staffRepository.findBySchoolId(effectiveSchoolId).stream()
                        .anyMatch(s -> s.getUserId() != null && s.getUserId().equals(existingUserId));
                if (duplicateByUser) {
                    throw new ConflictException("A staff member with this phone number already exists in this school.");
                }
            }
            userIdToUse = user.getId();
        } else {
            // Prevent duplicate staff profiles for the same user in the same school
            Long finalUserIdToUse = userIdToUse;
            staffRepository.findBySchoolId(effectiveSchoolId).stream()
                    .filter(s -> s.getUserId() != null && s.getUserId().equals(finalUserIdToUse))
                    .findFirst()
                    .ifPresent(s -> {
                        throw new ConflictException("User already has a staff profile in this school");
                    });
        }

        if (request.staffCode() != null && !request.staffCode().isBlank()) {
            String trimmedCode = request.staffCode().trim();
            boolean duplicateCode = staffRepository.findBySchoolId(effectiveSchoolId).stream()
                    .anyMatch(s -> s.getStaffCode() != null && s.getStaffCode().equalsIgnoreCase(trimmedCode));
            if (duplicateCode) {
                throw new ConflictException("A staff member with Staff ID '" + trimmedCode + "' already exists in this school.");
            }
        }

        if (normalizedEmail != null && !normalizedEmail.isBlank()) {
            boolean duplicateEmail = staffRepository.findBySchoolId(effectiveSchoolId).stream()
                    .anyMatch(s -> s.getEmail() != null && s.getEmail().trim().equalsIgnoreCase(normalizedEmail));
            if (duplicateEmail) {
                throw new ConflictException("A staff member with email '" + normalizedEmail + "' already exists in this school.");
            }
        }

        final Long finalResolvedUserId = userIdToUse;
        User user = userRepository.findById(finalResolvedUserId).orElseThrow(() -> new IllegalStateException("User not found"));

        // Assign new RBAC Role explicitly if provided
        boolean explicitRoleProvided = request.roleId() != null && !request.roleId().isBlank();
        if (explicitRoleProvided) {
            Role role = roleRepository.findById(request.roleId()).orElse(null);
            if (role != null) {
                boolean mappingExists = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(effectiveSchoolId, finalResolvedUserId)
                        .stream().anyMatch(m -> m.getRole().getId().equals(request.roleId()));
                if (!mappingExists) {
                    UserRoleMapping mapping = new UserRoleMapping();
                    mapping.setUser(user);
                    mapping.setSchoolId(effectiveSchoolId);
                    mapping.setRole(role);
                    mapping.setActive(true);
                    userRoleMappingRepository.save(mapping);
                }
            }
        } else {
            // Assign legacy School Role ONLY if no specific role is requested
            UserRole legacyRoleToAssign = request.designation() != null && request.designation().toLowerCase().contains("teacher") ? UserRole.TEACHER : UserRole.STAFF;
            boolean legacyRoleExists = userSchoolRoleRepository.existsByUserIdAndSchoolIdAndRoleAndStatusIgnoreCase(
                    finalResolvedUserId, effectiveSchoolId, legacyRoleToAssign, "ACTIVE");
            if (!legacyRoleExists) {
                UserSchoolRole usr = new UserSchoolRole();
                usr.setUser(user);
                usr.setSchool(school);
                usr.setRole(legacyRoleToAssign);
                usr.setStatus("ACTIVE");
                userSchoolRoleRepository.save(usr);
            }

            // Fallback to auto-syncing if no role explicitly provided
            userSchoolRoleRepository.findByUserIdAndStatusIgnoreCase(finalResolvedUserId, "ACTIVE").stream()
                    .filter(usr -> usr.getSchool().getId().equals(effectiveSchoolId))
                    .forEach(roleSyncService::syncUserSchoolRole);
        }

        Staff staff = new Staff();
        mapRequestToEntity(staff, request, school);
        staff.setUserId(userIdToUse);
        
        Staff savedStaff = staffRepository.save(staff);
        if (staffPayrollDetailsRepository != null && request.salary() != null) {
            StaffPayrollDetails details = staffPayrollDetailsRepository.findByStaffId(savedStaff.getId());
            if (details != null) {
                details.setBasicSalary(request.salary());
                HrStaffService.recalculatePercentageComponents(details);
                staffPayrollDetailsRepository.save(details);
            }
        }
        
        List<String> roles = List.of();
        if (savedStaff.getUserId() != null) {
            roles = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(effectiveSchoolId, savedStaff.getUserId())
                    .stream()
                    .map(mapping -> mapping.getRole().getName())
                    .toList();
        }
        
        StaffResponse response = toResponse(savedStaff, null, roles);
        
        if (generatedPassword != null) {
            return new StaffResponse(
                    response.id(), response.userId(), response.schoolId(), response.departmentId(),
                    response.designationId(), response.joiningDate(), response.salary(),
                    response.status(), response.firstName(), response.lastName(),
                    response.department(), response.designation(), response.photoUrl(),
                    response.phone(), response.email(), response.assignedClassAndSection(),
                    generatedPassword, response.roles(),
                    response.staffCode(), response.biometricId(), response.dateOfBirth(), response.gender(),
                    response.maritalStatus(), response.fatherName(), response.motherName(),
                    response.emergencyContact(), response.currentAddress(), response.permanentAddress(),
                    response.qualification(), response.workExperience(), response.contractType(),
                    response.workShift(), response.location(), response.notes(),
                    response.reportingManagerId(), response.reportingManagerName()
            );
        }
        
        return response;
    }

    @Transactional
    public StaffResponse updateStaff(Long id, Long schoolId, StaffRequest request) {
        authContextService.validateSameSchool(schoolId, request.schoolId());
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId != null ? schoolId : request.schoolId());
        Staff staff = findStaff(id, effectiveSchoolId);
        if (request.email() != null && !request.email().isBlank()) {
            String trimmedEmail = request.email().trim();
            boolean emailChanged = staff.getEmail() == null || !staff.getEmail().trim().equalsIgnoreCase(trimmedEmail);
            if (emailChanged) {
                boolean duplicateEmail = staffRepository.findBySchoolId(effectiveSchoolId).stream()
                        .anyMatch(s -> !s.getId().equals(staff.getId())
                                && s.getEmail() != null
                                && s.getEmail().trim().equalsIgnoreCase(trimmedEmail));
                if (duplicateEmail) {
                    throw new ConflictException("A staff member with email '" + trimmedEmail + "' already exists in this school.");
                }
            }
        }
        School school = getSchool(effectiveSchoolId);
        mapRequestToEntity(staff, request, school);
        
        String assignment = classTeacherAssignmentRepository.findBySchoolIdAndStaffIdAndStatus(effectiveSchoolId, staff.getId(), "ACTIVE").stream()
                .map(a -> {
                    String name = a.getSchoolClass().getName();
                    if (a.getSection() != null) {
                        name += " - " + a.getSection().getName();
                    }
                    return name;
                })
                .findFirst()
                .orElse(null);
                
        Staff savedStaff = staffRepository.save(staff);
        if (staffPayrollDetailsRepository != null && request.salary() != null) {
            StaffPayrollDetails details = staffPayrollDetailsRepository.findByStaffId(savedStaff.getId());
            if (details != null) {
                details.setBasicSalary(request.salary());
                HrStaffService.recalculatePercentageComponents(details);
                staffPayrollDetailsRepository.save(details);
            }
        }
        List<String> roles = List.of();
        if (savedStaff.getUserId() != null) {
            roles = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(effectiveSchoolId, savedStaff.getUserId())
                    .stream()
                    .map(mapping -> mapping.getRole().getName())
                    .toList();
        }
        return toResponse(savedStaff, assignment, roles);
    }

    @Transactional
    public void deleteStaff(Long id, Long schoolId) {
        Staff staff = findStaff(id, authContextService.resolveSchoolId(schoolId));
        staffRepository.delete(staff);
    }

    private Staff findStaff(Long id, Long schoolId) {
        return staffRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Staff not found for id " + id + " and schoolId " + schoolId
                ));
    }

    private School getSchool(Long schoolId) {
        return schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found for id " + schoolId));
    }

    private void mapRequestToEntity(Staff staff, StaffRequest request, School school) {
        if (request.userId() != null) {
            staff.setUserId(request.userId());
        }
        if (request.departmentId() != null) {
            staff.setDepartmentId(request.departmentId());
        }
        if (request.designationId() != null) {
            staff.setDesignationId(request.designationId());
        }
        staff.setJoiningDate(request.joiningDate());
        staff.setSalary(request.salary());
        staff.setStatus(request.status());
        staff.setSchool(school);
        staff.setFirstName(request.firstName());
        staff.setLastName(request.lastName());
        staff.setDepartment(request.department());
        staff.setDesignation(request.designation());
        if (request.photoUrl() != null) {
            staff.setPhotoUrl(request.photoUrl());
        }
        staff.setPhone(request.phone());
        staff.setEmail(request.email());
        staff.setStaffCode(request.staffCode());
        staff.setBiometricId(request.biometricId());
        staff.setDateOfBirth(request.dateOfBirth());
        staff.setGender(request.gender());
        staff.setMaritalStatus(request.maritalStatus());
        staff.setFatherName(request.fatherName());
        staff.setMotherName(request.motherName());
        staff.setEmergencyContact(request.emergencyContact());
        staff.setCurrentAddress(request.currentAddress());
        staff.setPermanentAddress(request.permanentAddress());
        staff.setQualification(request.qualification());
        staff.setWorkExperience(request.workExperience());
        staff.setContractType(request.contractType());
        staff.setWorkShift(request.workShift());
        staff.setLocation(request.location());
        staff.setNotes(request.notes());
        Long managerId = request.reportingManagerId();
        if (managerId != null) {
            validateReportingManager(staff.getId(), managerId, school.getId());
        }
        staff.setReportingManagerId(managerId);
    }

    private void validateReportingManager(Long staffId, Long managerId, Long schoolId) {
        if (staffId != null && staffId.equals(managerId)) {
            throw new IllegalArgumentException("A staff member cannot be their own reporting manager.");
        }
        Staff manager = staffRepository.findByIdAndSchoolId(managerId, schoolId)
                .orElseThrow(() -> new IllegalArgumentException("Reporting manager not found in this school."));
        // Cycle guard: walk up ancestor chain
        if (staffId != null) {
            java.util.Set<Long> visited = new java.util.HashSet<>();
            visited.add(staffId);
            Long cursor = manager.getReportingManagerId();
            int depth = 0;
            while (cursor != null && depth < 20) {
                if (!visited.add(cursor)) {
                    throw new IllegalArgumentException("Reporting manager assignment creates a circular hierarchy.");
                }
                cursor = staffRepository.findByIdAndSchoolId(cursor, schoolId)
                        .map(Staff::getReportingManagerId)
                        .orElse(null);
                depth++;
            }
        }
    }

    private StaffResponse toResponse(Staff staff) {
        List<String> roles = List.of();
        if (staff.getUserId() != null) {
            roles = userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(staff.getSchool().getId(), staff.getUserId())
                    .stream()
                    .map(mapping -> mapping.getRole().getName())
                    .toList();
        }
        return toResponse(staff, null, roles);
    }

    private StaffResponse toResponse(Staff staff, String assignedClassAndSection, List<String> roles) {
        return toResponse(staff, assignedClassAndSection, roles, null, null);
    }

    private StaffResponse toResponse(
            Staff staff,
            String assignedClassAndSection,
            List<String> roles,
            Map<Long, User> usersById,
            Map<Long, Staff> staffById
    ) {
        return toResponse(staff, assignedClassAndSection, roles, usersById, staffById, Map.of(), Map.of());
    }

    private StaffResponse toResponse(
            Staff staff, String assignedClassAndSection, List<String> roles,
            Map<Long, User> usersById, Map<Long, Staff> staffById,
            Map<Long, String> departments, Map<Long, String> designations
    ) {
        String firstName = staff.getFirstName();
        String lastName = staff.getLastName();
        String email = staff.getEmail();
        String phone = staff.getPhone();

        if (staff.getUserId() != null && (firstName == null || lastName == null || email == null)) {
            User user = usersById != null
                    ? usersById.get(staff.getUserId())
                    : userRepository.findById(staff.getUserId()).orElse(null);
            if (user != null) {
                if (firstName == null || lastName == null) {
                    String[] parts = user.getName() != null ? user.getName().split(" ", 2) : new String[]{"Unknown", ""};
                    if (firstName == null) firstName = parts[0];
                    if (lastName == null) lastName = parts.length > 1 ? parts[1] : "";
                }
                if (email == null) email = user.getEmail();
                if (phone == null) phone = user.getPhone();
            }
        }

        String reportingManagerName = null;
        if (staff.getReportingManagerId() != null) {
            Staff manager = staffById != null
                    ? staffById.get(staff.getReportingManagerId())
                    : staffRepository.findByIdAndSchoolId(staff.getReportingManagerId(), staff.getSchool().getId()).orElse(null);
            if (manager != null) {
                String fullName = ((manager.getFirstName() != null ? manager.getFirstName() : "") + " " + (manager.getLastName() != null ? manager.getLastName() : "")).trim();
                if (!fullName.isBlank()) {
                    reportingManagerName = fullName;
                }
            }
        }

        return new StaffResponse(
                staff.getId(),
                staff.getUserId(),
                staff.getSchool().getId(),
                staff.getDepartmentId(),
                staff.getDesignationId(),
                staff.getJoiningDate(),
                staff.getSalary(),
                staff.getStatus(),
                firstName,
                lastName,
                staff.getDepartmentId() != null ? departments.getOrDefault(staff.getDepartmentId(), staff.getDepartment()) : staff.getDepartment(),
                staff.getDesignationId() != null ? designations.getOrDefault(staff.getDesignationId(), staff.getDesignation()) : staff.getDesignation(),
                staff.getPhotoUrl(),
                phone,
                email,
                assignedClassAndSection,
                null,
                roles != null ? roles : List.of(),
                staff.getStaffCode(),
                staff.getBiometricId(),
                staff.getDateOfBirth(),
                staff.getGender(),
                staff.getMaritalStatus(),
                staff.getFatherName(),
                staff.getMotherName(),
                staff.getEmergencyContact(),
                staff.getCurrentAddress(),
                staff.getPermanentAddress(),
                staff.getQualification(),
                staff.getWorkExperience(),
                staff.getContractType(),
                staff.getWorkShift(),
                staff.getLocation(),
                staff.getNotes(),
                staff.getReportingManagerId(),
                reportingManagerName
        );
    }
}
