package com.exportautomation.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class SignupRequest {

    @NotBlank(message = "Login email is required")
    @Email(message = "Login email must be a valid email address")
    private String loginEmail;

    @NotBlank(message = "Password is required")
    @Size(min = 8, max = 128, message = "Password must be between 8 and 128 characters")
    private String password;

    @NotBlank(message = "Confirm password is required")
    private String confirmPassword;

    @NotBlank(message = "Firecrawl API key is required")
    private String firecrawlApiKey;

    @NotBlank(message = "Sending email address is required")
    @Email(message = "Sending email address must be a valid email address")
    private String sendingEmail;

    @NotBlank(message = "Gmail App Password is required")
    private String gmailAppPassword;

    public String getLoginEmail() { return loginEmail; }
    public void setLoginEmail(String loginEmail) { this.loginEmail = loginEmail; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getConfirmPassword() { return confirmPassword; }
    public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }

    public String getFirecrawlApiKey() { return firecrawlApiKey; }
    public void setFirecrawlApiKey(String firecrawlApiKey) { this.firecrawlApiKey = firecrawlApiKey; }

    public String getSendingEmail() { return sendingEmail; }
    public void setSendingEmail(String sendingEmail) { this.sendingEmail = sendingEmail; }

    public String getGmailAppPassword() { return gmailAppPassword; }
    public void setGmailAppPassword(String gmailAppPassword) { this.gmailAppPassword = gmailAppPassword; }
}
