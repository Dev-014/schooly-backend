package com.school.erp.service.hr;

import com.school.erp.entity.auth.RoleArchetype;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserRoleMapping;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.auth.RoleRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.security.AuthContextService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class StaffAccountActivationService {
    private final StaffRepository staffRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleMappingRepository mappings;
    private final AuthContextService auth;

    public record Activation(String phone) {}

    @Transactional
    public Activation activate(long schoolId, long staffId, String roleId, boolean linkExistingAccount, String requestedPhone) {
        var actor = auth.requireCurrentUser();
        if (actor.impersonatorId() != null || actor.role() != UserRole.ADMIN
                || !Objects.equals(actor.schoolId(), schoolId)
                || mappings.findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, actor.userId()).stream()
                .noneMatch(mapping -> mapping.getRole().isActive()
                        && mapping.getRole().getArchetype() == RoleArchetype.SCHOOL_ADMIN)) {
            throw new ForbiddenException("Only a school administrator can activate staff access.");
        }
        var staff = staffRepository.findForActivation(staffId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Staff profile not found."));
        if (!"ACTIVE".equalsIgnoreCase(staff.getStatus())) {
            throw new ConflictException("Activate the staff profile before granting login access.");
        }
        String phone = staff.getPhone() == null ? "" : staff.getPhone().strip();
        if (phone.isEmpty() && staff.getUserId() == null && requestedPhone != null && !requestedPhone.isBlank()) {
            phone = requestedPhone.strip();
            if (phone.matches("[0-9]{10}")) {
                staff.setPhone(phone);
            }
        }
        if (!phone.matches("[0-9]{10}")) {
            throw new BadRequestException("Add a valid 10-digit phone number to the staff profile first.");
        }
        var role = roleRepository.findById(roleId)
                .filter(item -> item.isActive() && (Objects.equals(item.getSchoolId(), schoolId)
                        || (item.isSystemRole() && item.getSchoolId() == null)))
                .filter(item -> item.getArchetype() == RoleArchetype.STAFF || item.getArchetype() == RoleArchetype.SCHOOL_ADMIN)
                .orElseThrow(() -> new BadRequestException("Choose an active staff role available to this school."));
        if (staff.getUserId() != null) {
            var existingUser = userRepository.findById(staff.getUserId()).orElseThrow(
                    () -> new ConflictException("The linked login account could not be found."));
            boolean sameRole = mappings.findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, existingUser.getId())
                    .stream().anyMatch(mapping -> mapping.getRole().getId().equals(roleId));
            if (sameRole && Objects.equals(existingUser.getPhone(), phone)) {
                return new Activation(phone);
            }
            throw new ConflictException("This staff profile already has a login account.");
        }
        var existing = userRepository.findByPhoneForUpdate(phone);
        User user;
        if (existing.isPresent()) {
            if (!linkExistingAccount) {
                throw new ConflictException("This phone belongs to an existing account. Confirm that it belongs to this staff member before linking it.");
            }
            user = existing.get();
            if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
                throw new ConflictException("The existing account is inactive. Reactivate it before linking the staff profile.");
            }
            if (staffRepository.findBySchoolIdAndUserId(schoolId, user.getId()).isPresent()) {
                throw new ConflictException("This account is already linked to another staff profile in this school.");
            }
        } else {
            user = new User();
            user.setPhone(phone);
            user.setName((Objects.toString(staff.getFirstName(), "") + " " + Objects.toString(staff.getLastName(), "")).strip());
            user.setEmail(staff.getEmail());
            user.setStatus("ACTIVE");
            user = userRepository.save(user);
        }
        boolean alreadyAssigned = mappings.findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, user.getId())
                .stream().anyMatch(mapping -> mapping.getRole().getId().equals(roleId));
        if (!alreadyAssigned) {
            var mapping = new UserRoleMapping();
            mapping.setSchoolId(schoolId);
            mapping.setUser(user);
            mapping.setRole(role);
            mapping.setActive(true);
            mappings.save(mapping);
        }
        staff.setUserId(user.getId());
        staffRepository.save(staff);
        return new Activation(phone);
    }
}
