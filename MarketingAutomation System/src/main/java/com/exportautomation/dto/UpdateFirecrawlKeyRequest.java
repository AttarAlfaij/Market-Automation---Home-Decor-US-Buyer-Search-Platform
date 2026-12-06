package com.exportautomation.dto;

import jakarta.validation.constraints.NotBlank;

public class UpdateFirecrawlKeyRequest {

    @NotBlank(message = "Firecrawl API key is required")
    private String firecrawlApiKey;

    public String getFirecrawlApiKey() { return firecrawlApiKey; }
    public void setFirecrawlApiKey(String firecrawlApiKey) { this.firecrawlApiKey = firecrawlApiKey; }
}
