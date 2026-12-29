package com.school.erp.service.auth;

import com.school.erp.config.MailProperties;
import com.school.erp.dto.auth.PasswordResetRequest;
import com.school.erp.dto.auth.PasswordResetSubmitRequest;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.common.PasswordResetToken;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.common.AccountRequestRepository;
import com.school.erp.repository.common.ImpersonationSessionRepository;
import com.school.erp.repository.common.PasswordResetTokenRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.JwtUtil;
import com.school.erp.service.email.EmailDeliveryResult;
import com.school.erp.service.email.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthManagementServicePasswordResetTest {

    private UserRepository userRepository;
    private PasswordResetTokenRepository tokenRepository;
    private EmailService emailService;
    private AuthManagementService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        tokenRepository = mock(PasswordResetTokenRepository.class);
        emailService = mock(EmailService.class);

        MailProperties mailProperties = new MailProperties();
        mailProperties.setFrontendBaseUrl("https://app.dm-tech.in");
        mailProperties.setPasswordResetExpiryMinutes(60);

        service = new AuthManagementService(
                userRepository,
                tokenRepository,
                mock(AccountRequestRepository.class),
                mock(SchoolRepository.class),
                mock(ImpersonationSessionRepository.class),
                mock(JwtUtil.class),
                emailService,
                mailProperties
        );

        when(emailService.sendPasswordResetEmail(anyString(), any(), anyString(), anyInt(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(EmailDeliveryResult.accepted("msg-1")));
    }

    @Test
    void requestPasswordReset_whenUserExists_shouldSaveTokenAndQueueEmailWithoutReturningToken() {
        User user = new User();
        user.setId(42L);
        user.setName("Meera Nair");
        user.setEmail("meera@dm-tech.in");
        when(userRepository.findByEmail("meera@dm-tech.in")).thenReturn(Optional.of(user));

        PasswordResetRequest req = new PasswordResetRequest();
        req.setEmail("meera@dm-tech.in");

        String returned = service.requestPasswordReset(req, null);

        assertThat(returned).isNull();

        ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        PasswordResetToken saved = tokenCaptor.getValue();
        assertThat(saved.getToken()).isNotBlank().hasSizeGreaterThanOrEqualTo(32);
        assertThat(saved.getExpiryDate()).isAfter(LocalDateTime.now().plusMinutes(50));

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(
                eq("meera@dm-tech.in"),
                eq("Meera Nair"),
                linkCaptor.capture(),
                eq(60),
                anyString()
        );
        assertThat(linkCaptor.getValue())
                .startsWith("https://app.dm-tech.in/reset-password?token=")
                .contains(saved.getToken());
    }

    @Test
    void requestPasswordReset_whenEmailUnknown_shouldNotThrowOrSendEmail() {
        when(userRepository.findByEmail("ghost@dm-tech.in")).thenReturn(Optional.empty());

        PasswordResetRequest req = new PasswordResetRequest();
        req.setEmail("ghost@dm-tech.in");

        String returned = service.requestPasswordReset(req, null);

        assertThat(returned).isNull();
        verify(tokenRepository, never()).save(any());
        verify(emailService, never()).sendPasswordResetEmail(any(), any(), any(), anyInt(), any());
    }

    @Test
    void submitPasswordReset_whenTokenValid_shouldHashPasswordAndMarkUsed() {
        User user = new User();
        user.setId(7L);
        PasswordResetToken token = new PasswordResetToken();
        token.setToken("valid-token");
        token.setUser(user);
        token.setStatus("PENDING");
        token.setExpiryDate(LocalDateTime.now().plusMinutes(30));

        when(tokenRepository.findByToken("valid-token")).thenReturn(Optional.of(token));

        PasswordResetSubmitRequest req = new PasswordResetSubmitRequest();
        req.setToken("valid-token");
        req.setNewPassword("StrongPass@2026");

        service.submitPasswordReset(req);

        assertThat(new BCryptPasswordEncoder().matches("StrongPass@2026", user.getPasswordHash())).isTrue();
        assertThat(token.getStatus()).isEqualTo("USED");
        assertThat(token.getUsedAt()).isNotNull();
        verify(userRepository).save(user);
        verify(tokenRepository).save(token);
    }

    @Test
    void submitPasswordReset_whenTokenExpired_shouldThrow() {
        PasswordResetToken token = new PasswordResetToken();
        token.setToken("expired-token");
        token.setStatus("PENDING");
        token.setExpiryDate(LocalDateTime.now().minusMinutes(1));

        when(tokenRepository.findByToken("expired-token")).thenReturn(Optional.of(token));

        PasswordResetSubmitRequest req = new PasswordResetSubmitRequest();
        req.setToken("expired-token");
        req.setNewPassword("StrongPass@2026");

        assertThatThrownBy(() -> service.submitPasswordReset(req))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
        assertThat(token.getStatus()).isEqualTo("EXPIRED");
        verify(userRepository, never()).save(any());
    }
}
