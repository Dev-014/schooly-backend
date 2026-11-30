package com.school.erp.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Startup guard for insecure configuration.
 * - In the "prod"/"production" profile it fails fast if the JWT secret is the built-in default or too short.
 * - In every other profile it logs a loud warning so the problem is never silent.
 */
@Component
@Slf4j
public class SecurityStartupValidator {

    private static final String DEFAULT_JWT_SECRET = "change-me-change-me-change-me-change-me-change-me";

    private final String jwtSecret;
    private final Environment environment;

    public SecurityStartupValidator(
            @Value("${app.jwt.secret}") String jwtSecret,
            Environment environment
    ) {
        this.jwtSecret = jwtSecret;
        this.environment = environment;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void validate() {
        boolean weak = jwtSecret == null || jwtSecret.length() < 32 || DEFAULT_JWT_SECRET.equals(jwtSecret);
        if (!weak) {
            return;
        }
        boolean production = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> p.equalsIgnoreCase("prod") || p.equalsIgnoreCase("production"));
        String message = "APP_JWT_SECRET is missing, too short (<32 chars) or still the built-in default. "
                + "Set a strong random secret via environment variable.";
        if (production) {
            throw new IllegalStateException(message);
        }
        log.warn("[SECURITY] {}", message);
    }
}
