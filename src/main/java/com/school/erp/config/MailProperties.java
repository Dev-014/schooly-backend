package com.school.erp.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@Data
@ConfigurationProperties(prefix = "app.mail")
public class MailProperties {

    /**
     * Mail transport mode: {@code smtp}, {@code log}, or {@code disabled}.
     */
    private String transport = "disabled";

    /**
     * Amazon SES SMTP endpoint for ap-south-1 (Mumbai).
     */
    private String host = "email-smtp.ap-south-1.amazonaws.com";

    /**
     * STARTTLS port for Amazon SES SMTP.
     */
    private int port = 587;

    /**
     * SES SMTP username supplied via SES_SMTP_USERNAME (or SMTP_USERNAME).
     */
    private String username = "";

    /**
     * SES SMTP password supplied via SES_SMTP_PASSWORD (or SMTP_PASSWORD).
     */
    private String password = "";

    /**
     * Verified sender email address.
     */
    private String fromAddress = "no-reply@dm-tech.in";

    /**
     * Sender display name.
     */
    private String fromName = "Schooly";

    private int connectionTimeoutMs = 5000;
    private int readTimeoutMs = 10000;
    private int writeTimeoutMs = 10000;

    /**
     * Base URL of the frontend web app used to build HTTPS action links.
     */
    private String frontendBaseUrl = "http://localhost:3000";

    private int passwordResetExpiryMinutes = 60;

    private Async async = new Async();

    @Data
    public static class Async {
        private int corePoolSize = 1;
        private int maxPoolSize = 2;
        private int queueCapacity = 50;
    }

    public boolean isSmtpEnabled() {
        return "smtp".equalsIgnoreCase(normalizedTransport());
    }

    public boolean isLogOnly() {
        return "log".equalsIgnoreCase(normalizedTransport());
    }

    public boolean isDisabled() {
        return !isSmtpEnabled() && !isLogOnly();
    }

    public String normalizedTransport() {
        return transport == null ? "disabled" : transport.trim().toLowerCase();
    }

    /**
     * Validates required configuration when SMTP transport is enabled so the application
     * fails fast on startup with a clear error message instead of silently failing at runtime.
     */
    public void validateForStartup() {
        String mode = normalizedTransport();
        if (!"smtp".equals(mode) && !"log".equals(mode) && !"disabled".equals(mode)) {
            throw new IllegalStateException(
                    "Invalid MAIL_TRANSPORT='" + transport + "'. Expected one of: smtp, log, disabled."
            );
        }
        if (!isSmtpEnabled()) {
            return;
        }
        if (!StringUtils.hasText(host)) {
            throw new IllegalStateException("SMTP_HOST must be configured when MAIL_TRANSPORT=smtp.");
        }
        if (port <= 0 || port > 65535) {
            throw new IllegalStateException("SMTP_PORT must be a valid TCP port (1-65535) when MAIL_TRANSPORT=smtp.");
        }
        if (!StringUtils.hasText(username)) {
            throw new IllegalStateException("SES_SMTP_USERNAME must be configured when MAIL_TRANSPORT=smtp.");
        }
        if (!StringUtils.hasText(password)) {
            throw new IllegalStateException("SES_SMTP_PASSWORD must be configured when MAIL_TRANSPORT=smtp.");
        }
        if (!StringUtils.hasText(fromAddress)) {
            throw new IllegalStateException("MAIL_FROM_ADDRESS must be configured when MAIL_TRANSPORT=smtp.");
        }
        if (connectionTimeoutMs <= 0 || readTimeoutMs <= 0 || writeTimeoutMs <= 0) {
            throw new IllegalStateException("SMTP timeout values must be greater than 0 ms.");
        }
    }
}
