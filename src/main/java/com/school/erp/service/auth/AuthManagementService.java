package com.school.erp.service.auth;

import com.school.erp.config.MailProperties;
import com.school.erp.dto.auth.AccountRequestSubmitRequest;
import com.school.erp.dto.auth.PermissionContextDto;
import com.school.erp.dto.auth.AuthTokenResponse;
import com.school.erp.dto.auth.PersonaDto;
import com.school.erp.dto.auth.PasswordResetRequest;
import com.school.erp.dto.auth.PasswordResetSubmitRequest;
import com.school.erp.entity.common.AccountRequest;
import com.school.erp.entity.common.PasswordResetToken;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.repository.common.AccountRequestRepository;
import com.school.erp.repository.common.ImpersonationSessionRepository;
import com.school.erp.repository.common.PasswordResetTokenRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.security.JwtUtil;
import com.school.erp.service.email.EmailService;
import com.school.erp.service.notification.NotificationDelivery;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthManagementService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final AccountRequestRepository accountRequestRepository;
    private final SchoolRepository schoolRepository;
    private final ImpersonationSessionRepository impersonationSessionRepository;
    private final JwtUtil jwtUtil;
    private final EmailService emailService;
    private final MailProperties mailProperties;

    @Transactional
    public String requestPasswordReset(PasswordResetRequest request, HttpServletRequest httpRequest) {
        String correlationId = UUID.randomUUID().toString();
        String normalizedEmail = request.getEmail() != null ? request.getEmail().trim() : "";

        Optional<User> userOpt = StringUtils.hasText(normalizedEmail)
                ? userRepository.findByEmail(normalizedEmail)
                : Optional.empty();

        if (userOpt.isEmpty()) {
            // Do not reveal whether an account exists for the supplied email address.
            log.info("Password reset requested for unrecognized email: correlationId={}", correlationId);
            return null;
        }

        User user = userOpt.get();
        int expiryMinutes = Math.max(5, mailProperties.getPasswordResetExpiryMinutes());

        // Generate a cryptographically strong URL-safe reset token (never logged).
        byte[] tokenBytes = new byte[32];
        SECURE_RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        PasswordResetToken resetToken = new PasswordResetToken();
        resetToken.setToken(token);
        resetToken.setUser(user);
        resetToken.setExpiryDate(LocalDateTime.now().plusMinutes(expiryMinutes));
        resetToken.setRequestIp(getClientIp(httpRequest));
        resetToken.setDeviceInfo(httpRequest != null ? httpRequest.getHeader("User-Agent") : null);

        passwordResetTokenRepository.save(resetToken);

        String resetLink = buildResetLink(token);
        String recipientEmail = user.getEmail();
        String recipientName = user.getName();

        // Dispatch email after transaction commit so SMTP errors cannot roll back DB
        // state.
        NotificationDelivery.afterCommit(() -> emailService.sendPasswordResetEmail(
                recipientEmail,
                recipientName,
                resetLink,
                expiryMinutes,
                correlationId));

        log.info("Password reset email queued: correlationId={} userId={} expiryMinutes={}",
                correlationId, user.getId(), expiryMinutes);
        return null;
    }

    private String buildResetLink(String token) {
        String baseUrl = mailProperties.getFrontendBaseUrl();
        if (!StringUtils.hasText(baseUrl)) {
            baseUrl = "http://localhost:3000";
        }
        String cleanBase = baseUrl.trim().replaceAll("/+$", "");
        String encodedToken = URLEncoder.encode(token, StandardCharsets.UTF_8);
        return cleanBase + "/reset-password?token=" + encodedToken;
    }

    @Transactional
    public void submitPasswordReset(PasswordResetSubmitRequest request) {
        PasswordResetToken resetToken = passwordResetTokenRepository.findByToken(request.getToken())
                .orElseThrow(() -> new IllegalArgumentException("Invalid token"));

        if (!resetToken.getStatus().equals("PENDING") || resetToken.getExpiryDate().isBefore(LocalDateTime.now())) {
            resetToken.setStatus("EXPIRED");
            passwordResetTokenRepository.save(resetToken);
            throw new IllegalArgumentException("Token is expired or already used");
        }

        if (request.getNewPassword() == null || request.getNewPassword().length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters long");
        }

        User user = resetToken.getUser();
        org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
        user.setPasswordHash(encoder.encode(request.getNewPassword()));
        user.setPasswordUpdatedAt(LocalDateTime.now());
        userRepository.save(user);

        resetToken.setStatus("USED");
        resetToken.setUsedAt(LocalDateTime.now());
        passwordResetTokenRepository.save(resetToken);
    }

    @Transactional
    public void submitAccountRequest(AccountRequestSubmitRequest request) {
        School school = schoolRepository.findById(request.getSchoolId())
                .orElseThrow(() -> new IllegalArgumentException("Invalid school selected"));

        AccountRequest accountRequest = new AccountRequest();
        accountRequest.setSchool(school);
        accountRequest.setRequestType("ACCOUNT_CREATION");
        accountRequest.setRequesterName(request.getName());
        accountRequest.setRequesterEmail(request.getEmail());
        accountRequest.setRequesterPhone(request.getPhone());
        accountRequest.setRequestedRole(request.getRequestedRole().toUpperCase());
        accountRequest.setDescription(request.getDescription());
        accountRequest.setStatus("PENDING");
        accountRequestRepository.save(accountRequest);
    }

    @Transactional
    public AuthTokenResponse stopImpersonation() {
        AuthenticatedUser currentUser = AuthContextHolder.get();
        if (currentUser == null || currentUser.impersonatorId() == null) {
            throw new IllegalArgumentException("Not currently impersonating anyone");
        }

        User impersonator = userRepository.findById(currentUser.impersonatorId())
                .orElseThrow(() -> new IllegalArgumentException("Impersonator not found"));

        impersonationSessionRepository
                .findFirstByOriginalUserIdAndStatusOrderByStartedAtDesc(impersonator.getId(), "ACTIVE")
                .ifPresent(session -> {
                    session.setStatus("STOPPED");
                    session.setEndedAt(LocalDateTime.now());
                    impersonationSessionRepository.save(session);
                });

        // Here we just hardcode UserRole.SUPER_ADMIN since only super admins can
        // impersonate for now.
        // Ideally we fetch the active role from UserSchoolRole
        String accessToken = jwtUtil.generateAccessToken(impersonator.getId(), null, UserRole.SUPER_ADMIN, null);
        String refreshToken = jwtUtil.generateRefreshToken(impersonator.getId(), null, UserRole.SUPER_ADMIN);

        return new AuthTokenResponse(
                impersonator.getId(),
                null,
                null, // not a student login
                impersonator.getName() != null ? impersonator.getName() : "",
                UserRole.SUPER_ADMIN.name(),
                accessToken,
                refreshToken,
                java.util.List.of(new PermissionContextDto("ALL", "GLOBAL")),
                java.util.List.of(new PersonaDto(UserRole.SUPER_ADMIN.name(), UserRole.SUPER_ADMIN.name(),
                        com.school.erp.entity.auth.RoleArchetype.SUPER_ADMIN)),
                new PersonaDto(UserRole.SUPER_ADMIN.name(), UserRole.SUPER_ADMIN.name(),
                        com.school.erp.entity.auth.RoleArchetype.SUPER_ADMIN));
    }

    private String getClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String xfHeader = request.getHeader("X-Forwarded-For");
        if (xfHeader == null) {
            return request.getRemoteAddr();
        }
        return xfHeader.split(",")[0];
    }
}
