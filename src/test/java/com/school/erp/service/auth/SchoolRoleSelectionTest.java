package com.school.erp.service.auth;

import com.school.erp.entity.auth.*;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.auth.*;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.JwtUtil;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SchoolRoleSelectionTest {
    @Test
    void selectsTheRequestedActiveRoleWithinTheSchool() {
        var users = mock(UserRepository.class);
        var mappings = mock(UserRoleMappingRepository.class);
        var sessions = mock(AuthSessionRepository.class);
        var parents = mock(StudentParentRepository.class);
        var schools = mock(SchoolRepository.class);
        var students = mock(StudentRepository.class);
        var jwt = mock(JwtUtil.class);
        var authorization = mock(AuthorizationService.class);
        var sync = mock(RoleSyncService.class);
        var permissions = mock(RolePermissionRepository.class);
        var service = new AuthService(users, mappings, sessions, parents, schools, students, jwt, authorization, sync, permissions);
        var user = new User();
        user.setId(1L);
        user.setName("School User");
        var studentRole = new Role();
        studentRole.setId("student");
        studentRole.setArchetype(RoleArchetype.STUDENT);
        studentRole.setActive(true);
        var adminRole = new Role();
        adminRole.setId("admin");
        adminRole.setArchetype(RoleArchetype.SCHOOL_ADMIN);
        adminRole.setActive(true);
        var student = new UserRoleMapping();
        student.setSchoolId(10L);
        student.setUser(user);
        student.setRole(studentRole);
        var admin = new UserRoleMapping();
        admin.setSchoolId(10L);
        admin.setUser(user);
        admin.setRole(adminRole);
        when(mappings.findBySchoolIdAndUserIdAndIsActiveTrue(10L, 1L)).thenReturn(List.of(student, admin));
        var school = new School();
        school.setId(10L);
        school.setStatus("ACTIVE");
        when(schools.findById(10L)).thenReturn(Optional.of(school));
        var result = service.selectSchool(1L, 10L, "ADMIN", null);
        assertEquals("ADMIN", result.role());
        verify(jwt).generateAccessToken(1L, 10L, UserRole.ADMIN);
        assertThrows(ResourceNotFoundException.class, () -> service.selectSchool(1L, 10L, "TEACHER", null));
        adminRole.setActive(false);
        assertThrows(ResourceNotFoundException.class, () -> service.selectSchool(1L, 10L, "ADMIN", null));
    }
}
