package com.school.erp.service.email;

import lombok.Builder;
import lombok.Value;

/**
 * Immutable transactional email payload.
 * Never include raw passwords, OTP secrets, or unescaped user input in logs derived from this object.
 */
@Value
@Builder
public class EmailMessage {
    String to;
    String subject;
    String textBody;
    String htmlBody;
    @Builder.Default
    String category = "GENERAL";
    String correlationId;
}
