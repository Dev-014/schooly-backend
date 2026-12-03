package com.school.erp.service.hr;

import com.school.erp.entity.auth.Role;
import com.school.erp.entity.auth.RoleArchetype;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.auth.UserRoleMapping;
import com.school.erp.entity.hr.Staff;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ConflictException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.repository.auth.RoleRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class StaffAccountActivationServiceTest {
    private final StaffRepository staff = mock(StaffRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final UserRoleMappingRepository mappings = mock(UserRoleMappingRepository.class);
    private final AuthContextService auth = mock(AuthContextService.class);
    private final StaffAccountActivationService service = new StaffAccountActivationService(staff, users, roles, mappings, auth);

    private void admin() {
        when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(4L, 7L, UserRole.ADMIN));
        Role role = new Role();
        role.setActive(true);
        role.setArchetype(RoleArchetype.SCHOOL_ADMIN);
        UserRoleMapping mapping = new UserRoleMapping();
        mapping.setRole(role);
        when(mappings.findBySchoolIdAndUserIdAndIsActiveTrue(7L, 4L)).thenReturn(List.of(mapping));
    }

    private Staff profile() {
        Staff profile = new Staff();
        profile.setFirstName("Asha");
        profile.setStatus("ACTIVE");
        profile.setPhone("9876543210");
        when(staff.findForActivation(11L, 7L)).thenReturn(Optional.of(profile));
        return profile;
    }

    @Test
    void createsOneAccountAndOnlyTheSelectedRole() {
        admin();
        Staff profile = profile();
        Role role = new Role();
        role.setActive(true);
        role.setSchoolId(7L);
        role.setId("teacher");
        role.setArchetype(RoleArchetype.STAFF);
        when(roles.findById("teacher")).thenReturn(Optional.of(role));
        when(users.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(42L);
            return user;
        });
        var result = service.activate(7L, 11L, "teacher", false, null);
        var userCaptor = ArgumentCaptor.forClass(User.class);
        verify(users).save(userCaptor.capture());
        assertEquals("9876543210", result.phone());
        assertEquals(42L, profile.getUserId());
        var mappingCaptor = ArgumentCaptor.forClass(UserRoleMapping.class);
        verify(mappings).save(mappingCaptor.capture());
        assertSame(role, mappingCaptor.getValue().getRole());
        assertEquals(7L, mappingCaptor.getValue().getSchoolId());
        when(users.findById(42L)).thenReturn(Optional.of(userCaptor.getValue()));
        when(mappings.findBySchoolIdAndUserIdAndIsActiveTrue(7L, 42L)).thenReturn(List.of(mappingCaptor.getValue()));
        assertEquals(result, service.activate(7L, 11L, "teacher", false, null));
        verify(users, times(1)).save(any());
        verify(mappings, times(1)).save(any());
    }

    @Test
    void preventsCrossSchoolAccessAndExistingAccountLinking() {
        when(auth.requireCurrentUser()).thenReturn(new AuthenticatedUser(4L, 8L, UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () -> service.activate(7L, 11L, "teacher", false, null));
        admin();
        profile();
        Role staffRole = new Role();
        staffRole.setActive(true);
        staffRole.setSchoolId(7L);
        staffRole.setArchetype(RoleArchetype.STAFF);
        when(roles.findById("teacher")).thenReturn(Optional.of(staffRole));
        User existing = new User();
        existing.setId(88L);
        existing.setPhone("9876543210");
        existing.setStatus("ACTIVE");
        when(users.findByPhoneForUpdate("9876543210")).thenReturn(Optional.of(existing));
        assertThrows(ConflictException.class, () -> service.activate(7L, 11L, "teacher", false, null));
        verify(users, never()).save(any());
        service.activate(7L, 11L, "teacher", true, null);
        verify(users, never()).save(any());
        assertEquals(88L, staff.findForActivation(11L, 7L).orElseThrow().getUserId());
    }

    @Test
    void rejectsRoleFromAnotherSchool() {
        admin();
        profile();
        Role role = new Role();
        role.setActive(true);
        role.setSchoolId(8L);
        role.setArchetype(RoleArchetype.STAFF);
        when(roles.findById("teacher")).thenReturn(Optional.of(role));
        assertThrows(BadRequestException.class, () -> service.activate(7L, 11L, "teacher", false, null));
        verify(users, never()).save(any());
    }

    @Test
    void usesPhoneSuppliedForImportedProfileWithoutOne() {
        admin();
        Staff profile = profile();
        profile.setPhone(null);
        Role role = new Role();
        role.setActive(true);
        role.setSchoolId(7L);
        role.setId("teacher");
        role.setArchetype(RoleArchetype.STAFF);
        when(roles.findById("teacher")).thenReturn(Optional.of(role));
        when(users.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(43L);
            return user;
        });
        assertEquals("9123456780", service.activate(7L, 11L, "teacher", false, "9123456780").phone());
        assertEquals("9123456780", profile.getPhone());
        profile.setPhone(null);
        profile.setUserId(null);
        assertThrows(BadRequestException.class, () -> service.activate(7L, 11L, "teacher", false, "123"));
    }
}
