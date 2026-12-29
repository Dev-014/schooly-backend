package com.school.erp.service.email;

import com.school.erp.config.MailProperties;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Production Amazon SES SMTP implementation backed by Spring's {@link JavaMailSender}.
 * Supports plain-text, HTML, and multipart messages with safe logging that never exposes
 * SMTP credentials, OTP values, password-reset tokens, or full email bodies.
 */
@Slf4j
@Service
public class SesSmtpEmailService implements EmailService {

    private final JavaMailSender mailSender;
    private final MailProperties mailProperties;
    private final EmailTemplateService templateService;
    private final Executor mailTaskExecutor;

    public SesSmtpEmailService(
            JavaMailSender mailSender,
            MailProperties mailProperties,
            EmailTemplateService templateService,
            @Qualifier("mailTaskExecutor") Executor mailTaskExecutor
    ) {
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
        this.templateService = templateService;
        this.mailTaskExecutor = mailTaskExecutor;
    }

    @Override
    public EmailDeliveryResult send(EmailMessage message) {
        String correlationId = StringUtils.hasText(message.getCorrelationId())
                ? message.getCorrelationId()
                : UUID.randomUUID().toString();
        String category = StringUtils.hasText(message.getCategory()) ? message.getCategory() : "GENERAL";
        String maskedRecipient = maskEmail(message.getTo());

        if (!isValidEmailFormat(message.getTo())) {
            log.warn("Email submission rejected before SMTP: correlationId={} category={} recipient={} status={}",
                    correlationId, category, maskedRecipient, EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT);
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT,
                    "Recipient email address is missing or invalid"
            );
        }

        if (mailProperties.isLogOnly()) {
            log.info("Email submission simulated (MAIL_TRANSPORT=log): correlationId={} category={} recipient={} subject=\"{}\"",
                    correlationId, category, maskedRecipient, sanitizeForLog(message.getSubject()));
            return EmailDeliveryResult.loggedOnly();
        }

        if (mailProperties.isDisabled()) {
            log.info("Email submission skipped (MAIL_TRANSPORT=disabled): correlationId={} category={} recipient={}",
                    correlationId, category, maskedRecipient);
            return EmailDeliveryResult.skippedDisabled();
        }

        log.info("Email submission initiated: correlationId={} category={} recipient={} host={}",
                correlationId, category, maskedRecipient, mailProperties.getHost());

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            boolean hasText = StringUtils.hasText(message.getTextBody());
            boolean hasHtml = StringUtils.hasText(message.getHtmlBody());
            boolean multipart = hasText && hasHtml;

            MimeMessageHelper helper = new MimeMessageHelper(
                    mimeMessage,
                    multipart,
                    StandardCharsets.UTF_8.name()
            );

            InternetAddress from = new InternetAddress(
                    mailProperties.getFromAddress().trim(),
                    StringUtils.hasText(mailProperties.getFromName()) ? mailProperties.getFromName().trim() : "Schooly",
                    StandardCharsets.UTF_8.name()
            );
            helper.setFrom(from);
            helper.setTo(message.getTo().trim());
            helper.setSubject(message.getSubject() != null ? message.getSubject() : "");

            if (multipart) {
                helper.setText(message.getTextBody(), message.getHtmlBody());
            } else if (hasHtml) {
                helper.setText(message.getHtmlBody(), true);
            } else {
                helper.setText(hasText ? message.getTextBody() : "", false);
            }

            mimeMessage.setHeader("X-Schooly-Correlation-Id", correlationId);
            mimeMessage.setHeader("X-Schooly-Category", category);
            mimeMessage.saveChanges();

            String messageId = mimeMessage.getMessageID();
            mailSender.send(mimeMessage);

            // Note: Acceptance by SES SMTP does NOT guarantee final inbox delivery.
            log.info("Email accepted by SMTP relay (delivery pending): correlationId={} category={} recipient={} messageId={}",
                    correlationId, category, maskedRecipient, messageId);
            return EmailDeliveryResult.accepted(messageId);
        } catch (Exception ex) {
            EmailDeliveryResult result = EmailExceptionClassifier.classify(ex);
            log.error("Email submission failed: correlationId={} category={} recipient={} status={} reason=\"{}\"",
                    correlationId, category, maskedRecipient, result.getStatus(), result.getSafeReason());
            return result;
        }
    }

    @Override
    public CompletableFuture<EmailDeliveryResult> sendAsync(EmailMessage message) {
        try {
            return CompletableFuture.supplyAsync(() -> send(message), mailTaskExecutor);
        } catch (Exception ex) {
            EmailDeliveryResult result = EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_PROVIDER,
                    "Mail executor rejected email task"
            );
            log.error("Failed to schedule async email: correlationId={} category={} recipient={} status={}",
                    message.getCorrelationId(), message.getCategory(), maskEmail(message.getTo()), result.getStatus());
            return CompletableFuture.completedFuture(result);
        }
    }

    @Override
    public EmailDeliveryResult sendPlainText(String to, String subject, String textBody, String category, String correlationId) {
        return send(EmailMessage.builder()
                .to(to)
                .subject(subject)
                .textBody(textBody)
                .category(category)
                .correlationId(correlationId)
                .build());
    }

    @Override
    public EmailDeliveryResult sendHtml(String to, String subject, String htmlBody, String category, String correlationId) {
        return send(EmailMessage.builder()
                .to(to)
                .subject(subject)
                .htmlBody(htmlBody)
                .category(category)
                .correlationId(correlationId)
                .build());
    }

    @Override
    public EmailDeliveryResult sendMultipart(String to, String subject, String textBody, String htmlBody, String category, String correlationId) {
        return send(EmailMessage.builder()
                .to(to)
                .subject(subject)
                .textBody(textBody)
                .htmlBody(htmlBody)
                .category(category)
                .correlationId(correlationId)
                .build());
    }

    @Override
    public CompletableFuture<EmailDeliveryResult> sendPasswordResetEmail(
            String toEmail,
            String recipientName,
            String resetLink,
            int expiryMinutes,
            String correlationId
    ) {
        EmailMessage email = templateService.buildPasswordResetEmail(
                toEmail,
                recipientName,
                resetLink,
                expiryMinutes,
                correlationId
        );
        return sendAsync(email);
    }

    static String maskEmail(String email) {
        if (!StringUtils.hasText(email)) {
            return "<empty>";
        }
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        if (at <= 0 || at == trimmed.length() - 1) {
            return "<invalid>";
        }
        String local = trimmed.substring(0, at);
        String domain = trimmed.substring(at + 1);
        if (local.length() == 1) {
            return "*@" + domain;
        }
        return local.charAt(0) + "***@" + domain;
    }

    private boolean isValidEmailFormat(String email) {
        if (!StringUtils.hasText(email)) {
            return false;
        }
        String trimmed = email.trim();
        if (trimmed.contains("\r") || trimmed.contains("\n")) {
            return false;
        }
        try {
            InternetAddress address = new InternetAddress(trimmed);
            address.validate();
            return trimmed.contains("@");
        } catch (Exception ex) {
            return false;
        }
    }

    private String sanitizeForLog(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\r', ' ').replace('\n', ' ');
    }
}
