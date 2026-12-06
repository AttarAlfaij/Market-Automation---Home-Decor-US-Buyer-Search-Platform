package com.exportautomation.dto;

import jakarta.validation.constraints.NotBlank;

public class UpdateGmailAppPasswordRequest {

    @NotBlank(message = "Gmail App Password is required")
    private String gmailAppPassword;

    public String getGmailAppPassword() { return gmailAppPassword; }
    public void setGmailAppPassword(String gmailAppPassword) { this.gmailAppPassword = gmailAppPassword; }
}
