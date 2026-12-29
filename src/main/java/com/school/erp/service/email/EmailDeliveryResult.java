package com.school.erp.service.email;

import lombok.Value;

/**
 * Outcome of submitting an email to the SMTP transport.
 * Note: {@link Status#ACCEPTED_BY_SMTP} indicates Amazon SES accepted the message for relay;
 * it does NOT guarantee inbox delivery, absence of bounces, or absence of spam complaints.
 */
@Value
public class EmailDeliveryResult {

    public enum Status {
        ACCEPTED_BY_SMTP,
        LOGGED_ONLY,
        SKIPPED_DISABLED,
        FAILED_AUTH,
        FAILED_INVALID_RECIPIENT,
        FAILED_SANDBOX_RESTRICTION,
        FAILED_TIMEOUT,
        FAILED_NETWORK,
        FAILED_PROVIDER
    }

    Status status;
    String messageId;
    String safeReason;

    public boolean isAccepted() {
        return status == Status.ACCEPTED_BY_SMTP;
    }

    public static EmailDeliveryResult accepted(String messageId) {
        return new EmailDeliveryResult(Status.ACCEPTED_BY_SMTP, messageId, "Accepted by SMTP relay");
    }

    public static EmailDeliveryResult loggedOnly() {
        return new EmailDeliveryResult(Status.LOGGED_ONLY, null, "Logged locally (MAIL_TRANSPORT=log)");
    }

    public static EmailDeliveryResult skippedDisabled() {
        return new EmailDeliveryResult(Status.SKIPPED_DISABLED, null, "Skipped (MAIL_TRANSPORT=disabled)");
    }

    public static EmailDeliveryResult failure(Status status, String safeReason) {
        return new EmailDeliveryResult(status, null, safeReason);
    }
}
