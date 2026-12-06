package com.exportautomation.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public class UpdateSendingEmailRequest {

    @NotBlank(message = "Sending email address is required")
    @Email(message = "Sending email address must be a valid email address")
    private String sendingEmail;

    private String gmailAppPassword;

    public String getSendingEmail() { return sendingEmail; }
    public void setSendingEmail(String sendingEmail) { this.sendingEmail = sendingEmail; }

    public String getGmailAppPassword() { return gmailAppPassword; }
    public void setGmailAppPassword(String gmailAppPassword) { this.gmailAppPassword = gmailAppPassword; }
}
