package com.school.erp.service.email;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EmailTemplateServiceTest {

    private final EmailTemplateService templateService = new EmailTemplateService();

    @Test
    void buildPasswordResetEmail_shouldContainRequiredBrandingAndSecurityElements() {
        String resetLink = "https://app.dm-tech.in/reset-password?token=secure-token-123";
        EmailMessage email = templateService.buildPasswordResetEmail(
                "parent@dm-tech.in",
                "Aarav Sharma",
                resetLink,
                60,
                "corr-1"
        );

        assertThat(email.getTo()).isEqualTo("parent@dm-tech.in");
        assertThat(email.getSubject()).isEqualTo("Reset your Schooly password");
        assertThat(email.getCategory()).isEqualTo("PASSWORD_RESET");
        assertThat(email.getCorrelationId()).isEqualTo("corr-1");

        assertThat(email.getTextBody())
                .contains("Hi Aarav Sharma")
                .contains(resetLink)
                .contains("1 hour")
                .contains("did not request a password reset");

        assertThat(email.getHtmlBody())
                .contains("Schooly")
                .contains("Hi Aarav Sharma")
                .contains(resetLink)
                .contains("1 hour")
                .contains("did not request a password reset")
                .doesNotContain("password_hash");
    }

    @Test
    void buildPasswordResetEmail_shouldEscapeHtmlInRecipientName() {
        EmailMessage email = templateService.buildPasswordResetEmail(
                "user@dm-tech.in",
                "<script>alert(1)</script>",
                "https://app.dm-tech.in/reset-password?token=abc",
                30,
                "corr-2"
        );

        assertThat(email.getHtmlBody())
                .doesNotContain("<script>")
                .contains("&lt;script&gt;alert(1)&lt;/script&gt;")
                .contains("30 minutes");
    }
}
