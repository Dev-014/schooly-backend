package com.school.erp.service.email;

import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

/**
 * Renders Schooly-branded transactional email templates (both HTML and plain text).
 * Escapes all dynamic values for HTML safety and never includes passwords or raw secrets in templates.
 */
@Service
public class EmailTemplateService {

    public static final String PASSWORD_RESET_SUBJECT = "Reset your Schooly password";

    public EmailMessage buildPasswordResetEmail(
            String toEmail,
            String recipientName,
            String resetLink,
            int expiryMinutes,
            String correlationId
    ) {
        String safeName = StringUtils.hasText(recipientName) ? recipientName.trim() : "there";
        String escapedName = HtmlUtils.htmlEscape(safeName);
        String escapedLink = HtmlUtils.htmlEscape(resetLink);
        String expiryText = formatExpiry(expiryMinutes);

        String textBody = """
                Hi %s,

                We received a request to reset the password for your Schooly account.

                Use the secure link below to set a new password (expires in %s):
                %s

                For your security, this link can only be used once.

                If you did not request a password reset, you can safely ignore this email. Your current password will remain unchanged.

                Regards,
                Schooly Team
                """.formatted(safeName, expiryText, resetLink);

        String htmlBody = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>Reset your Schooly password</title>
                </head>
                <body style="margin:0;padding:0;background-color:#f4f7fb;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#1e293b;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:560px;background-color:#ffffff;border-radius:12px;border:1px solid #e2e8f0;overflow:hidden;">
                          <tr>
                            <td style="background-color:#1d4ed8;padding:20px 28px;">
                              <span style="font-size:20px;font-weight:700;color:#ffffff;letter-spacing:-0.01em;">Schooly</span>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:28px;">
                              <h1 style="margin:0 0 12px;font-size:20px;font-weight:700;color:#0f172a;">Reset your password</h1>
                              <p style="margin:0 0 16px;font-size:15px;line-height:1.6;color:#334155;">Hi %s,</p>
                              <p style="margin:0 0 24px;font-size:15px;line-height:1.6;color:#334155;">
                                We received a request to reset the password for your Schooly account. Click the button below to choose a new password.
                              </p>
                              <table role="presentation" cellspacing="0" cellpadding="0" style="margin:0 0 24px;">
                                <tr>
                                  <td style="border-radius:8px;background-color:#1d4ed8;">
                                    <a href="%s" style="display:inline-block;padding:12px 24px;font-size:15px;font-weight:600;color:#ffffff;text-decoration:none;">
                                      Reset Password
                                    </a>
                                  </td>
                                </tr>
                              </table>
                              <p style="margin:0 0 12px;font-size:13px;line-height:1.6;color:#475569;">
                                This secure link will expire in <strong>%s</strong> and can only be used once.
                              </p>
                              <p style="margin:0 0 20px;font-size:13px;line-height:1.6;color:#64748b;word-break:break-all;">
                                If the button does not work, copy and paste this link into your browser:<br />
                                <a href="%s" style="color:#1d4ed8;">%s</a>
                              </p>
                              <hr style="border:none;border-top:1px solid #e2e8f0;margin:24px 0;" />
                              <p style="margin:0;font-size:13px;line-height:1.5;color:#64748b;">
                                If you did not request a password reset, you can safely ignore this email. Your current password remains unchanged.
                              </p>
                            </td>
                          </tr>
                          <tr>
                            <td style="background-color:#f8fafc;padding:16px 28px;font-size:12px;color:#94a3b8;text-align:center;">
                              &copy; Schooly School ERP &middot; Automated message, please do not reply.
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(escapedName, escapedLink, HtmlUtils.htmlEscape(expiryText), escapedLink, escapedLink);

        return EmailMessage.builder()
                .to(toEmail)
                .subject(PASSWORD_RESET_SUBJECT)
                .textBody(textBody)
                .htmlBody(htmlBody)
                .category("PASSWORD_RESET")
                .correlationId(correlationId)
                .build();
    }

    public EmailMessage buildBrandedNotificationEmail(
            String toEmail,
            String recipientName,
            String subject,
            String heading,
            String bodyParagraph,
            String category,
            String correlationId
    ) {
        String safeName = StringUtils.hasText(recipientName) ? recipientName.trim() : "there";
        String textBody = """
                Hi %s,

                %s

                Regards,
                Schooly Team
                """.formatted(safeName, bodyParagraph);

        String htmlBody = """
                <!DOCTYPE html>
                <html lang="en">
                <head><meta charset="UTF-8" /><title>%s</title></head>
                <body style="margin:0;padding:0;background-color:#f4f7fb;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#1e293b;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:560px;background-color:#ffffff;border-radius:12px;border:1px solid #e2e8f0;overflow:hidden;">
                          <tr>
                            <td style="background-color:#1d4ed8;padding:20px 28px;">
                              <span style="font-size:20px;font-weight:700;color:#ffffff;">Schooly</span>
                            </td>
                          </tr>
                          <tr>
                            <td style="padding:28px;">
                              <h1 style="margin:0 0 12px;font-size:20px;font-weight:700;color:#0f172a;">%s</h1>
                              <p style="margin:0 0 12px;font-size:15px;line-height:1.6;color:#334155;">Hi %s,</p>
                              <p style="margin:0 0 12px;font-size:15px;line-height:1.6;color:#334155;">%s</p>
                            </td>
                          </tr>
                          <tr>
                            <td style="background-color:#f8fafc;padding:16px 28px;font-size:12px;color:#94a3b8;text-align:center;">
                              &copy; Schooly School ERP &middot; Automated message, please do not reply.
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(
                HtmlUtils.htmlEscape(subject),
                HtmlUtils.htmlEscape(heading),
                HtmlUtils.htmlEscape(safeName),
                HtmlUtils.htmlEscape(bodyParagraph)
        );

        return EmailMessage.builder()
                .to(toEmail)
                .subject(subject)
                .textBody(textBody)
                .htmlBody(htmlBody)
                .category(category != null ? category : "NOTIFICATION")
                .correlationId(correlationId)
                .build();
    }

    private String formatExpiry(int expiryMinutes) {
        if (expiryMinutes <= 0) {
            return "60 minutes";
        }
        if (expiryMinutes % 60 == 0) {
            int hours = expiryMinutes / 60;
            return hours == 1 ? "1 hour" : hours + " hours";
        }
        return expiryMinutes == 1 ? "1 minute" : expiryMinutes + " minutes";
    }
}
