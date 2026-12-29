package com.school.erp.service.email;

import java.util.concurrent.CompletableFuture;

/**
 * Reusable transactional email delivery service decoupled from business logic.
 */
public interface EmailService {

    /**
     * Submits a prepared email synchronously and returns a classified outcome.
     * Never throws for SMTP transport failures.
     */
    EmailDeliveryResult send(EmailMessage message);

    /**
     * Submits a prepared email on the bounded async mail executor.
     */
    CompletableFuture<EmailDeliveryResult> sendAsync(EmailMessage message);

    /**
     * Sends a plain-text email.
     */
    EmailDeliveryResult sendPlainText(String to, String subject, String textBody, String category, String correlationId);

    /**
     * Sends an HTML-only email.
     */
    EmailDeliveryResult sendHtml(String to, String subject, String htmlBody, String category, String correlationId);

    /**
     * Sends a multipart email containing both plain-text fallback and HTML content.
     */
    EmailDeliveryResult sendMultipart(String to, String subject, String textBody, String htmlBody, String category, String correlationId);

    /**
     * Queues a branded password-reset email asynchronously.
     */
    CompletableFuture<EmailDeliveryResult> sendPasswordResetEmail(
            String toEmail,
            String recipientName,
            String resetLink,
            int expiryMinutes,
            String correlationId
    );
}
