package com.school.erp.config;

import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MailConfigTest {

    private final MailConfig mailConfig = new MailConfig();

    @Test
    void javaMailSender_whenSmtpEnabled_shouldConfigureSesStartTlsAndTimeouts() {
        MailProperties props = new MailProperties();
        props.setTransport("smtp");
        props.setHost("email-smtp.ap-south-1.amazonaws.com");
        props.setPort(587);
        props.setUsername("AKIA_TEST_USER");
        props.setPassword("TEST_SECRET");
        props.setFromAddress("no-reply@dm-tech.in");
        props.setFromName("Schooly");
        props.setConnectionTimeoutMs(4000);
        props.setReadTimeoutMs(9000);
        props.setWriteTimeoutMs(8000);

        JavaMailSender sender = mailConfig.javaMailSender(props);

        assertThat(sender).isInstanceOf(JavaMailSenderImpl.class);
        JavaMailSenderImpl impl = (JavaMailSenderImpl) sender;
        assertThat(impl.getHost()).isEqualTo("email-smtp.ap-south-1.amazonaws.com");
        assertThat(impl.getPort()).isEqualTo(587);
        assertThat(impl.getUsername()).isEqualTo("AKIA_TEST_USER");

        Properties smtp = impl.getJavaMailProperties();
        assertThat(smtp.getProperty("mail.smtp.auth")).isEqualTo("true");
        assertThat(smtp.getProperty("mail.smtp.starttls.enable")).isEqualTo("true");
        assertThat(smtp.getProperty("mail.smtp.starttls.required")).isEqualTo("true");
        assertThat(smtp.getProperty("mail.smtp.ssl.checkserveridentity")).isEqualTo("true");
        assertThat(smtp.getProperty("mail.smtp.connectiontimeout")).isEqualTo("4000");
        assertThat(smtp.getProperty("mail.smtp.timeout")).isEqualTo("9000");
        assertThat(smtp.getProperty("mail.smtp.writetimeout")).isEqualTo("8000");
    }

    @Test
    void javaMailSender_whenSmtpEnabledAndCredentialsMissing_shouldFailFast() {
        MailProperties props = new MailProperties();
        props.setTransport("smtp");
        props.setUsername("");
        props.setPassword("");

        assertThatThrownBy(() -> mailConfig.javaMailSender(props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SES_SMTP_USERNAME");
    }

    @Test
    void javaMailSender_whenPasswordMissing_shouldFailFast() {
        MailProperties props = new MailProperties();
        props.setTransport("smtp");
        props.setUsername("AKIA_TEST_USER");
        props.setPassword("   ");

        assertThatThrownBy(() -> mailConfig.javaMailSender(props))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SES_SMTP_PASSWORD");
    }

    @Test
    void javaMailSender_whenDisabled_shouldInitializeWithoutCredentials() {
        MailProperties props = new MailProperties();
        props.setTransport("disabled");
        props.setUsername("");
        props.setPassword("");

        JavaMailSender sender = mailConfig.javaMailSender(props);
        assertThat(sender).isNotNull();
    }

    @Test
    void validateForStartup_whenTransportInvalid_shouldThrow() {
        MailProperties props = new MailProperties();
        props.setTransport("carrier-pigeon");

        assertThatThrownBy(props::validateForStartup)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Invalid MAIL_TRANSPORT");
    }
}
