package com.school.erp.service.auth;

import com.school.erp.dto.auth.AccountCredentialsResponse;
import com.school.erp.dto.auth.ChangePasswordRequest;
import com.school.erp.dto.auth.CredentialLoginRequest;
import com.school.erp.dto.auth.LoginVerifyResponse;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.student.Student;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.UnauthorizedException;
import com.school.erp.repository.auth.AuthSessionRepository;
import com.school.erp.repository.auth.RolePermissionRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.student.StudentParentRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceCredentialsTest {

    @Mock private UserRepository userRepository;
    @Mock private UserRoleMappingRepository userRoleMappingRepository;
    @Mock private AuthSessionRepository authSessionRepository;
    @Mock private StudentParentRepository studentParentRepository;
    @Mock private SchoolRepository schoolRepository;
    @Mock private StudentRepository studentRepository;
    @Mock private JwtUtil jwtUtil;
    @Mock private AuthorizationService authorizationService;
    @Mock private RoleSyncService roleSyncService;
    @Mock private RolePermissionRepository rolePermissionRepository;

    private AuthService authService;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                userRepository, userRoleMappingRepository, authSessionRepository,
                studentParentRepository, schoolRepository, studentRepository,
                jwtUtil, authorizationService, roleSyncService, rolePermissionRepository
        );
    }

    private User activeUserWithPassword(String password) {
        User u = new User();
        u.setId(10L);
        u.setName("Meera Admin");
        u.setEmail("meera@dm-tech.in");
        u.setPhone("9876543210");
        u.setUsername("meera.admin");
        u.setStatus("ACTIVE");
        u.setPasswordHash(encoder.encode(password));
        return u;
    }

    private void stubStudentRole(User user) {
        Student s = new Student();
        s.setId(55L);
        s.setName("Meera Admin");
        s.setAdmissionNo("ADM-055");
        when(userRoleMappingRepository.findByUserIdAndIsActiveTrue(user.getId())).thenReturn(List.of());
        when(studentParentRepository.findByIdParentUserId(user.getId())).thenReturn(List.of());
        when(studentRepository.findByUserId(user.getId())).thenReturn(List.of(s));
        when(jwtUtil.generateAccessToken(eq(user.getId()), any(), eq(UserRole.STUDENT))).thenReturn("acc-tok");
        when(jwtUtil.generateRefreshToken(eq(user.getId()), any(), eq(UserRole.STUDENT))).thenReturn("ref-tok");
        when(rolePermissionRepository.findBySchoolIdAndRoleId(isNull(), eq("role_student_global"))).thenReturn(List.of());
    }

    @Test
    void loginWithCredentials_byEmail_shouldSucceed() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findByEmailIgnoreCase("MEERA@DM-TECH.IN")).thenReturn(Optional.of(user));
        stubStudentRole(user);

        LoginVerifyResponse res = authService.loginWithCredentials(
                new CredentialLoginRequest("MEERA@DM-TECH.IN", "Schooly@123"), null);

        assertThat(res.accessToken()).isEqualTo("acc-tok");
        assertThat(res.userId()).isEqualTo(10L);
    }

    @Test
    void loginWithCredentials_byPhoneWithCountryCode_shouldSucceed() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findByPhone("919876543210")).thenReturn(Optional.empty());
        when(userRepository.findByPhone("9876543210")).thenReturn(Optional.of(user));
        stubStudentRole(user);

        LoginVerifyResponse res = authService.loginWithCredentials(
                new CredentialLoginRequest("+91 98765 43210", "Schooly@123"), null);

        assertThat(res.accessToken()).isEqualTo("acc-tok");
    }

    @Test
    void loginWithCredentials_byUsername_shouldSucceed() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findByUsernameIgnoreCase("Meera.Admin")).thenReturn(Optional.of(user));
        stubStudentRole(user);

        LoginVerifyResponse res = authService.loginWithCredentials(
                new CredentialLoginRequest("Meera.Admin", "Schooly@123"), null);

        assertThat(res.accessToken()).isEqualTo("acc-tok");
    }

    @Test
    void loginWithCredentials_wrongPassword_shouldThrowUnauthorized() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findByEmailIgnoreCase("meera@dm-tech.in")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.loginWithCredentials(
                new CredentialLoginRequest("meera@dm-tech.in", "WrongPass"), null))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Invalid credentials");
    }

    @Test
    void loginWithCredentials_inactiveUser_shouldThrowUnauthorized() {
        User user = activeUserWithPassword("Schooly@123");
        user.setStatus("INACTIVE");
        when(userRepository.findByEmailIgnoreCase("meera@dm-tech.in")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.loginWithCredentials(
                new CredentialLoginRequest("meera@dm-tech.in", "Schooly@123"), null))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    void getAccountCredentials_shouldNeverExposePasswordHash() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(userRoleMappingRepository.findByUserIdAndIsActiveTrue(10L)).thenReturn(List.of());
        when(studentRepository.findByUserId(10L)).thenReturn(List.of());

        AccountCredentialsResponse res = authService.getAccountCredentials(10L);

        assertThat(res.username()).isEqualTo("meera.admin");
        assertThat(res.email()).isEqualTo("meera@dm-tech.in");
        assertThat(res.phone()).isEqualTo("9876543210");
        assertThat(res.hasPassword()).isTrue();
    }

    @Test
    void updateUsername_duplicate_shouldThrowBadRequest() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));
        when(userRepository.existsByUsernameIgnoreCaseAndIdNot("taken.user", 10L)).thenReturn(true);

        assertThatThrownBy(() -> authService.updateUsername(10L, "taken.user"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already taken");
    }

    @Test
    void changePassword_validCurrentPassword_shouldUpdateHash() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        authService.changePassword(10L, new ChangePasswordRequest("Schooly@123", "NewStrong@2026"));

        assertThat(encoder.matches("NewStrong@2026", user.getPasswordHash())).isTrue();
        assertThat(user.getPasswordUpdatedAt()).isNotNull();
        verify(userRepository).save(user);
    }

    @Test
    void changePassword_wrongCurrentPassword_shouldThrowBadRequest() {
        User user = activeUserWithPassword("Schooly@123");
        when(userRepository.findById(10L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> authService.changePassword(
                10L, new ChangePasswordRequest("WrongCurrent", "NewStrong@2026")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("incorrect");
        verify(userRepository, never()).save(any());
    }
}
