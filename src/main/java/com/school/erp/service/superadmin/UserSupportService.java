package com.school.erp.service.superadmin;

import com.school.erp.config.MailProperties;
import com.school.erp.dto.superadmin.PasswordResetDTO;
import com.school.erp.dto.superadmin.UserRequestDTO;
import com.school.erp.entity.common.PasswordReset;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.common.UserRequest;
import com.school.erp.repository.common.PasswordResetRepository;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.common.UserRequestRepository;
import com.school.erp.service.email.EmailService;
import com.school.erp.service.notification.NotificationDelivery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserSupportService {

    private final PasswordResetRepository passwordResetRepository;
    private final UserRequestRepository userRequestRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final MailProperties mailProperties;

    @Transactional
    public PasswordResetDTO sendPasswordResetLink(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));
        
        PasswordReset reset = PasswordReset.builder()
                .user(user)
                .build();
        
        passwordResetRepository.save(reset);

        String correlationId = UUID.randomUUID().toString();
        if (StringUtils.hasText(user.getEmail())) {
            String baseUrl = StringUtils.hasText(mailProperties.getFrontendBaseUrl())
                    ? mailProperties.getFrontendBaseUrl().trim().replaceAll("/+$", "")
                    : "http://localhost:3000";
            String encodedToken = URLEncoder.encode(reset.getToken().toString(), StandardCharsets.UTF_8);
            String resetLink = baseUrl + "/reset-password?token=" + encodedToken;
            String recipientEmail = user.getEmail();
            String recipientName = user.getName();
            int expiryMinutes = Math.max(5, mailProperties.getPasswordResetExpiryMinutes());

            NotificationDelivery.afterCommit(() ->
                    emailService.sendPasswordResetEmail(
                            recipientEmail,
                            recipientName,
                            resetLink,
                            expiryMinutes,
                            correlationId
                    )
            );
            log.info("Admin-initiated password reset email queued: correlationId={} userId={}", correlationId, userId);
        } else {
            log.warn("Admin-initiated password reset skipped email (user has no email): correlationId={} userId={}",
                    correlationId, userId);
        }

        return mapToPasswordResetDTO(reset);
    }
    
    @Transactional(readOnly = true)
    public List<PasswordResetDTO> getAllPasswordResets() {
        return passwordResetRepository.findAll().stream()
                .map(this::mapToPasswordResetDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<UserRequestDTO> getAllUserRequests(String status) {
        List<UserRequest> requests = status != null && !status.isEmpty() 
                ? userRequestRepository.findByStatus(status) 
                : userRequestRepository.findAll();
                
        return requests.stream()
                .map(this::mapToUserRequestDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public UserRequestDTO approveUserRequest(Long requestId) {
        UserRequest request = userRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Request not found"));
        
        request.setStatus("APPROVED");
        userRequestRepository.save(request);
        
        // Additional logic like actually elevating the role would go here
        
        return mapToUserRequestDTO(request);
    }

    @Transactional
    public UserRequestDTO rejectUserRequest(Long requestId, String notes) {
        UserRequest request = userRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Request not found"));
        
        request.setStatus("REJECTED");
        if (notes != null && !notes.isEmpty()) {
            request.setNotes(notes);
        }
        userRequestRepository.save(request);
        
        return mapToUserRequestDTO(request);
    }

    private PasswordResetDTO mapToPasswordResetDTO(PasswordReset reset) {
        return PasswordResetDTO.builder()
                .id(reset.getId())
                .userId(reset.getUser().getId())
                .userName(reset.getUser().getName() != null ? reset.getUser().getName() : "Unknown User")
                .userEmail(reset.getUser().getEmail())
                .token(reset.getToken() != null ? reset.getToken().toString() : null)
                .status(reset.getStatus())
                .expiresAt(reset.getExpiresAt())
                .createdAt(reset.getCreatedAt())
                .build();
    }

    private UserRequestDTO mapToUserRequestDTO(UserRequest request) {
        return UserRequestDTO.builder()
                .id(request.getId())
                .userId(request.getUser().getId())
                .userName(request.getUser().getName() != null ? request.getUser().getName() : "Unknown User")
                .userEmail(request.getUser().getEmail())
                .schoolId(request.getSchool() != null ? request.getSchool().getId() : null)
                .schoolName(request.getSchool() != null ? request.getSchool().getName() : null)
                .requestType(request.getRequestType())
                .status(request.getStatus())
                .notes(request.getNotes())
                .createdAt(request.getCreatedAt())
                .build();
    }
}
