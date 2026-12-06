package com.exportautomation.service;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Dispatches transactional password-reset emails without ever logging the reset token
 * or exposing system credentials.
 */
@Service
public class PasswordResetEmailService {

    private static final Logger logger = LoggerFactory.getLogger(PasswordResetEmailService.class);

    @Autowired(required = false)
    private JavaMailSender systemMailSender;

    @Value("${mail.from:}")
    private String systemFromAddress;

    @Value("${spring.mail.username:}")
    private String systemMailUsername;

    @Value("${app.frontend.base-url:http://localhost:8090}")
    private String frontendBaseUrl;

    public void sendPasswordResetEmail(String recipientEmail, String rawResetToken) {
        if (systemMailSender == null) {
            logger.warn("System JavaMailSender is not configured; cannot dispatch password reset email.");
            return;
        }

        String from = (systemFromAddress != null && !systemFromAddress.isBlank())
                ? systemFromAddress
                : systemMailUsername;
        if (from == null || from.isBlank()) {
            logger.warn("System sender address is not configured; cannot dispatch password reset email.");
            return;
        }

        String resetUrl = frontendBaseUrl.replaceAll("/+$", "") + "/#reset-password?token=" + rawResetToken;
        String html = "<div style=\"font-family:Segoe UI,Arial,sans-serif;max-width:560px;margin:0 auto;\">"
                + "<h2>Password Reset Request</h2>"
                + "<p>We received a request to reset your MarketAuto account password.</p>"
                + "<p>Use the link below within 30 minutes to choose a new password:</p>"
                + "<p><a href=\"" + resetUrl + "\" style=\"display:inline-block;padding:10px 18px;"
                + "background:#1a73e8;color:#ffffff;text-decoration:none;border-radius:6px;\">Reset Password</a></p>"
                + "<p>Or paste this single-use reset token in the reset form:</p>"
                + "<p style=\"font-family:monospace;background:#f4f6f8;padding:10px;border-radius:4px;\">"
                + rawResetToken + "</p>"
                + "<p>If you did not request a password reset, you can safely ignore this email.</p>"
                + "</div>";

        try {
            MimeMessage message = systemMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(recipientEmail);
            helper.setSubject("MarketAuto - Password Reset Instructions");
            helper.setText(html, true);
            systemMailSender.send(message);
            logger.info("Password reset email dispatched to {}", recipientEmail);
        } catch (Exception e) {
            logger.error("Failed to send password reset email to {}: {}", recipientEmail, e.getMessage());
        }
    }
}
