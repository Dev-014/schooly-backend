package com.school.erp.service.email;

import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.SendFailedException;
import jakarta.mail.internet.AddressException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Classifies SMTP and JavaMail exceptions into safe, non-sensitive categories for logging and metrics.
 */
public final class EmailExceptionClassifier {

    private EmailExceptionClassifier() {}

    public static EmailDeliveryResult classify(Throwable ex) {
        if (ex == null) {
            return EmailDeliveryResult.failure(EmailDeliveryResult.Status.FAILED_PROVIDER, "Unknown email failure");
        }

        if (hasCause(ex, MailAuthenticationException.class) || hasCause(ex, AuthenticationFailedException.class)) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_AUTH,
                    "SMTP authentication failed (verify SES_SMTP_USERNAME / SES_SMTP_PASSWORD and AWS region)"
            );
        }

        if (hasCause(ex, SocketTimeoutException.class)) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_TIMEOUT,
                    "SMTP connection or read/write timeout"
            );
        }

        if (hasCause(ex, ConnectException.class) || hasCause(ex, UnknownHostException.class)) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_NETWORK,
                    "Unable to reach SMTP host (network/DNS/firewall failure)"
            );
        }

        if (hasCause(ex, AddressException.class) || hasCause(ex, MailParseException.class)) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT,
                    "Invalid recipient or message address format"
            );
        }

        String combinedMessage = collectMessages(ex).toLowerCase(Locale.ROOT);

        // Amazon SES Sandbox / unverified recipient rejection
        if (combinedMessage.contains("email address is not verified")
                || combinedMessage.contains("identities failed the check")
                || combinedMessage.contains("sandbox")) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_SANDBOX_RESTRICTION,
                    "SES sandbox restriction: recipient or sender identity is not verified"
            );
        }

        if (combinedMessage.contains("timeout") || combinedMessage.contains("timed out")) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_TIMEOUT,
                    "SMTP operation timed out"
            );
        }

        if (ex instanceof MailSendException sendEx) {
            for (Exception failed : sendEx.getMessageExceptions()) {
                if (failed instanceof SendFailedException sfe) {
                    Address[] invalid = sfe.getInvalidAddresses();
                    if (invalid != null && invalid.length > 0) {
                        return EmailDeliveryResult.failure(
                                EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT,
                                "SMTP server rejected recipient address"
                        );
                    }
                }
            }
        }

        if (hasCause(ex, SendFailedException.class)) {
            if (combinedMessage.contains("invalid") || combinedMessage.contains("recipient") || combinedMessage.contains("user unknown")) {
                return EmailDeliveryResult.failure(
                        EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT,
                        "SMTP server rejected recipient address"
                );
            }
        }

        if (combinedMessage.contains("auth") || combinedMessage.contains("535") || combinedMessage.contains("530")) {
            return EmailDeliveryResult.failure(
                    EmailDeliveryResult.Status.FAILED_AUTH,
                    "SMTP authentication rejected"
            );
        }

        return EmailDeliveryResult.failure(
                EmailDeliveryResult.Status.FAILED_PROVIDER,
                "SMTP submission failed (" + ex.getClass().getSimpleName() + ")"
        );
    }

    private static boolean hasCause(Throwable ex, Class<? extends Throwable> type) {
        Throwable current = ex;
        int depth = 0;
        while (current != null && depth < 12) {
            if (type.isInstance(current)) {
                return true;
            }
            if (current instanceof MailSendException mse) {
                for (Exception nested : mse.getMessageExceptions()) {
                    if (hasCause(nested, type)) {
                        return true;
                    }
                }
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    private static String collectMessages(Throwable ex) {
        StringBuilder sb = new StringBuilder();
        Throwable current = ex;
        int depth = 0;
        while (current != null && depth < 12) {
            if (current.getMessage() != null) {
                sb.append(current.getMessage()).append(' ');
            }
            if (current instanceof MailSendException mse) {
                for (Exception nested : mse.getMessageExceptions()) {
                    if (nested.getMessage() != null) {
                        sb.append(nested.getMessage()).append(' ');
                    }
                }
            }
            current = current.getCause();
            depth++;
        }
        return sb.toString();
    }
}
