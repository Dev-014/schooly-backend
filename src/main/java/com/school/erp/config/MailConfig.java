package com.school.erp.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

@Slf4j
@Configuration
@EnableConfigurationProperties(MailProperties.class)
public class MailConfig {

    @Bean
    public JavaMailSender javaMailSender(MailProperties mailProperties) {
        mailProperties.validateForStartup();

        JavaMailSenderImpl mailSender = new JavaMailSenderImpl();
        mailSender.setDefaultEncoding(StandardCharsets.UTF_8.name());

        if (!mailProperties.isSmtpEnabled()) {
            log.info("Transactional mail transport configured as '{}' (SMTP connection disabled).",
                    mailProperties.normalizedTransport());
            return mailSender;
        }

        mailSender.setHost(mailProperties.getHost().trim());
        mailSender.setPort(mailProperties.getPort());
        mailSender.setUsername(mailProperties.getUsername().trim());
        mailSender.setPassword(mailProperties.getPassword());

        Properties props = mailSender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.starttls.required", "true");
        props.put("mail.smtp.ssl.checkserveridentity", "true");
        props.put("mail.smtp.connectiontimeout", String.valueOf(mailProperties.getConnectionTimeoutMs()));
        props.put("mail.smtp.timeout", String.valueOf(mailProperties.getReadTimeoutMs()));
        props.put("mail.smtp.writetimeout", String.valueOf(mailProperties.getWriteTimeoutMs()));
        props.put("mail.debug", "false");

        log.info("Amazon SES SMTP configured: host={} port={} starttls=required from={} timeouts(ms)=[{},{},{}]",
                mailProperties.getHost().trim(),
                mailProperties.getPort(),
                mailProperties.getFromAddress().trim(),
                mailProperties.getConnectionTimeoutMs(),
                mailProperties.getReadTimeoutMs(),
                mailProperties.getWriteTimeoutMs());

        return mailSender;
    }

    /**
     * Bounded executor for non-blocking transactional email submission.
     * Drops oldest/overflow tasks safely with logging via a custom RejectedExecutionHandler
     * rather than blocking web request threads indefinitely.
     */
    @Bean(name = "mailTaskExecutor")
    public Executor mailTaskExecutor(MailProperties mailProperties) {
        MailProperties.Async async = mailProperties.getAsync();
        int core = Math.max(1, async.getCorePoolSize());
        int max = Math.max(core, async.getMaxPoolSize());
        int queue = Math.max(1, async.getQueueCapacity());

        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(queue);
        executor.setThreadNamePrefix("mail-sender-");
        executor.setDaemon(true);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.setRejectedExecutionHandler((runnable, pool) ->
                log.error("Transactional email task rejected because mail queue is full (capacity={}, active={}).",
                        queue, pool.getActiveCount()));
        executor.initialize();
        return executor;
    }
}
