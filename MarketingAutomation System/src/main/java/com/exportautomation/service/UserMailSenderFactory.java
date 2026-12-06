package com.exportautomation.service;

import com.exportautomation.exception.CredentialValidationException;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.Properties;

/**
 * Creates isolated JavaMailSender instances per authenticated user using that user's
 * own sending email and decrypted Gmail App Password.
 */
@Component
public class UserMailSenderFactory {

    public JavaMailSender createGmailSender(String sendingEmail, String gmailAppPassword) {
        if (sendingEmail == null || sendingEmail.isBlank()) {
            throw new CredentialValidationException("Sending email address is not configured for your account.");
        }
        if (gmailAppPassword == null || gmailAppPassword.isBlank()) {
            throw new CredentialValidationException("Gmail App Password is not configured for your account.");
        }

        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost("smtp.gmail.com");
        sender.setPort(587);
        sender.setUsername(sendingEmail.trim());
        sender.setPassword(gmailAppPassword);

        Properties props = sender.getJavaMailProperties();
        props.put("mail.transport.protocol", "smtp");
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", "true");
        props.put("mail.smtp.starttls.required", "true");
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");

        return sender;
    }

    public void testGmailConnection(String sendingEmail, String gmailAppPassword) {
        JavaMailSenderImpl sender = (JavaMailSenderImpl) createGmailSender(sendingEmail, gmailAppPassword);
        try {
            sender.testConnection();
        } catch (AuthenticationFailedException e) {
            throw new CredentialValidationException("Gmail SMTP authentication failed for the provided sending email and App Password.");
        } catch (MessagingException e) {
            throw new CredentialValidationException("Could not verify Gmail SMTP connection: " + e.getMessage());
        }
    }
}
