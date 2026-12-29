package com.school.erp.service.email;

import com.school.erp.config.MailProperties;
import jakarta.mail.Address;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.net.SocketTimeoutException;
import java.util.Properties;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SesSmtpEmailServiceTest {

    private JavaMailSender mailSender;
    private MailProperties mailProperties;
    private SesSmtpEmailService emailService;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        mailProperties = new MailProperties();
        mailProperties.setTransport("smtp");
        mailProperties.setHost("email-smtp.ap-south-1.amazonaws.com");
        mailProperties.setPort(587);
        mailProperties.setUsername("AKIA_TEST");
        mailProperties.setPassword("SECRET_TEST");
        mailProperties.setFromAddress("no-reply@dm-tech.in");
        mailProperties.setFromName("Schooly");

        Executor syncExecutor = Runnable::run;
        emailService = new SesSmtpEmailService(
                mailSender,
                mailProperties,
                new EmailTemplateService(),
                syncExecutor
        );

        when(mailSender.createMimeMessage())
                .thenAnswer(inv -> new MimeMessage(Session.getInstance(new Properties())));
    }

    @Test
    void sendMultipart_whenValid_shouldAcceptBySmtpWithConfiguredSender() throws Exception {
        EmailDeliveryResult result = emailService.sendMultipart(
                "admin@dm-tech.in",
                "Reset your Schooly password",
                "Plain body",
                "<p>HTML body</p>",
                "PASSWORD_RESET",
                "corr-100"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.ACCEPTED_BY_SMTP);
        assertThat(result.isAccepted()).isTrue();

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage sent = captor.getValue();
        InternetAddress from = (InternetAddress) sent.getFrom()[0];
        assertThat(from.getAddress()).isEqualTo("no-reply@dm-tech.in");
        assertThat(from.getPersonal()).isEqualTo("Schooly");
        assertThat(sent.getHeader("X-Schooly-Correlation-Id", null)).isEqualTo("corr-100");
        assertThat(sent.getHeader("X-Schooly-Category", null)).isEqualTo("PASSWORD_RESET");
    }

    @Test
    void send_whenAuthFails_shouldClassifyAsFailedAuth() {
        doThrow(new MailAuthenticationException("535 Authentication Credentials Invalid"))
                .when(mailSender).send(any(MimeMessage.class));

        EmailDeliveryResult result = emailService.sendPlainText(
                "admin@dm-tech.in", "Test", "Hello", "TEST", "corr-auth"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.FAILED_AUTH);
        assertThat(result.isAccepted()).isFalse();
    }

    @Test
    void send_whenTimeoutOccurs_shouldClassifyAsFailedTimeout() {
        doThrow(new MailSendException("Failed", new SocketTimeoutException("Read timed out")))
                .when(mailSender).send(any(MimeMessage.class));

        EmailDeliveryResult result = emailService.sendPlainText(
                "admin@dm-tech.in", "Test", "Hello", "TEST", "corr-timeout"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.FAILED_TIMEOUT);
    }

    @Test
    void send_whenSesSandboxRejectsRecipient_shouldClassifyAsSandboxRestriction() {
        doThrow(new MailSendException("554 Message rejected: Email address is not verified."))
                .when(mailSender).send(any(MimeMessage.class));

        EmailDeliveryResult result = emailService.sendPlainText(
                "unverified@example.com", "Test", "Hello", "TEST", "corr-sandbox"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.FAILED_SANDBOX_RESTRICTION);
    }

    @Test
    void send_whenInvalidRecipientSmtpError_shouldClassifyAsInvalidRecipient() throws Exception {
        SendFailedException sfe = new SendFailedException(
                "Invalid recipient",
                null,
                new Address[0],
                new Address[0],
                new Address[]{new InternetAddress("bad@example.com")}
        );
        doThrow(new MailSendException("Failed", sfe))
                .when(mailSender).send(any(MimeMessage.class));

        EmailDeliveryResult result = emailService.sendPlainText(
                "bad@example.com", "Test", "Hello", "TEST", "corr-invalid"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT);
    }

    @Test
    void send_whenFormatInvalid_shouldRejectBeforeCallingSmtp() {
        EmailDeliveryResult result = emailService.sendPlainText(
                "not-an-email", "Test", "Hello", "TEST", "corr-bad"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.FAILED_INVALID_RECIPIENT);
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void send_whenDisabled_shouldSkipSmtp() {
        mailProperties.setTransport("disabled");

        EmailDeliveryResult result = emailService.sendPlainText(
                "admin@dm-tech.in", "Test", "Hello", "TEST", "corr-disabled"
        );

        assertThat(result.getStatus()).isEqualTo(EmailDeliveryResult.Status.SKIPPED_DISABLED);
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void maskEmail_shouldHideLocalPart() {
        assertThat(SesSmtpEmailService.maskEmail("principal@dm-tech.in")).isEqualTo("p***@dm-tech.in");
        assertThat(SesSmtpEmailService.maskEmail("a@dm-tech.in")).isEqualTo("*@dm-tech.in");
        assertThat(SesSmtpEmailService.maskEmail("")).isEqualTo("<empty>");
    }
}
