package com.exportautomation.dto;

import com.exportautomation.entity.User;
import java.time.LocalDateTime;

public class UserProfileResponse {

    private Long id;
    private String loginEmail;
    private String sendingEmail;
    private boolean firecrawlApiKeyConfigured;
    private boolean gmailAppPasswordConfigured;
    private boolean legacyOwner;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static UserProfileResponse fromUser(User user) {
        UserProfileResponse dto = new UserProfileResponse();
        dto.setId(user.getId());
        dto.setLoginEmail(user.getLoginEmail());
        dto.setSendingEmail(user.getSendingEmail());
        dto.setFirecrawlApiKeyConfigured(
                user.getFirecrawlApiKeyEncrypted() != null && !user.getFirecrawlApiKeyEncrypted().isBlank());
        dto.setGmailAppPasswordConfigured(
                user.getGmailAppPasswordEncrypted() != null && !user.getGmailAppPasswordEncrypted().isBlank());
        dto.setLegacyOwner(user.isLegacyOwner());
        dto.setCreatedAt(user.getCreatedAt());
        dto.setUpdatedAt(user.getUpdatedAt());
        return dto;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getLoginEmail() { return loginEmail; }
    public void setLoginEmail(String loginEmail) { this.loginEmail = loginEmail; }

    public String getSendingEmail() { return sendingEmail; }
    public void setSendingEmail(String sendingEmail) { this.sendingEmail = sendingEmail; }

    public boolean isFirecrawlApiKeyConfigured() { return firecrawlApiKeyConfigured; }
    public void setFirecrawlApiKeyConfigured(boolean firecrawlApiKeyConfigured) { this.firecrawlApiKeyConfigured = firecrawlApiKeyConfigured; }

    public boolean isGmailAppPasswordConfigured() { return gmailAppPasswordConfigured; }
    public void setGmailAppPasswordConfigured(boolean gmailAppPasswordConfigured) { this.gmailAppPasswordConfigured = gmailAppPasswordConfigured; }

    public boolean isLegacyOwner() { return legacyOwner; }
    public void setLegacyOwner(boolean legacyOwner) { this.legacyOwner = legacyOwner; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
