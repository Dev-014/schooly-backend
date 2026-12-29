package com.school.erp.config;

import com.school.erp.entity.auth.User;
import com.school.erp.repository.auth.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Idempotent startup backfill that assigns a BCrypt-hashed predictable default password
 * to existing users who previously logged in via Mobile OTP and have no password_hash yet.
 * Never logs the raw password value.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DefaultPasswordBackfillRunner implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.auth.default-password-backfill.enabled:true}")
    private boolean enabled;

    @Value("${app.auth.default-password-backfill.value:Schooly@123}")
    private String defaultPassword;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!enabled || defaultPassword == null || defaultPassword.isBlank()) {
            return;
        }
        List<User> usersWithoutPassword = userRepository.findByPasswordHashIsNullOrPasswordHash("");
        if (usersWithoutPassword.isEmpty()) {
            return;
        }
        String encoded = passwordEncoder.encode(defaultPassword);
        LocalDateTime now = LocalDateTime.now();
        for (User user : usersWithoutPassword) {
            user.setPasswordHash(encoded);
            user.setPasswordUpdatedAt(now);
        }
        userRepository.saveAll(usersWithoutPassword);
        log.info("Default password backfill completed for {} existing user(s) without password_hash.",
                usersWithoutPassword.size());
    }
}
