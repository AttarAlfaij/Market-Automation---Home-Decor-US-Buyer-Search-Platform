package com.exportautomation.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_email", nullable = false, unique = true, length = 255)
    private String loginEmail;

    @JsonIgnore
    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @JsonIgnore
    @Column(name = "firecrawl_api_key_encrypted", columnDefinition = "TEXT")
    private String firecrawlApiKeyEncrypted;

    @Column(name = "sending_email", length = 255)
    private String sendingEmail;

    @JsonIgnore
    @Column(name = "gmail_app_password_encrypted", columnDefinition = "TEXT")
    private String gmailAppPasswordEncrypted;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "is_legacy_owner", nullable = false)
    private boolean legacyOwner = false;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public User() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getLoginEmail() { return loginEmail; }
    public void setLoginEmail(String loginEmail) { this.loginEmail = loginEmail; }

    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }

    public String getFirecrawlApiKeyEncrypted() { return firecrawlApiKeyEncrypted; }
    public void setFirecrawlApiKeyEncrypted(String firecrawlApiKeyEncrypted) { this.firecrawlApiKeyEncrypted = firecrawlApiKeyEncrypted; }

    public String getSendingEmail() { return sendingEmail; }
    public void setSendingEmail(String sendingEmail) { this.sendingEmail = sendingEmail; }

    public String getGmailAppPasswordEncrypted() { return gmailAppPasswordEncrypted; }
    public void setGmailAppPasswordEncrypted(String gmailAppPasswordEncrypted) { this.gmailAppPasswordEncrypted = gmailAppPasswordEncrypted; }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public boolean isLegacyOwner() { return legacyOwner; }
    public void setLegacyOwner(boolean legacyOwner) { this.legacyOwner = legacyOwner; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
