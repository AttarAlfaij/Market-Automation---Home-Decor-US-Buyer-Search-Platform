package com.exportautomation.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "campaign_recipient_exclusions")
public class CampaignRecipientExclusion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "campaign_id", nullable = false)
    private Long campaignId;

    @Column(name = "buyer_id", nullable = false)
    private Long buyerId;

    @Column(name = "created_at")
    private LocalDateTime createdAt;

    public CampaignRecipientExclusion() {}

    public CampaignRecipientExclusion(Long userId, Long campaignId, Long buyerId) {
        this.userId = userId;
        this.campaignId = campaignId;
        this.buyerId = buyerId;
        this.createdAt = LocalDateTime.now();
    }

    public CampaignRecipientExclusion(Long campaignId, Long buyerId) {
        this.campaignId = campaignId;
        this.buyerId = buyerId;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public Long getCampaignId() { return campaignId; }
    public void setCampaignId(Long campaignId) { this.campaignId = campaignId; }

    public Long getBuyerId() { return buyerId; }
    public void setBuyerId(Long buyerId) { this.buyerId = buyerId; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}