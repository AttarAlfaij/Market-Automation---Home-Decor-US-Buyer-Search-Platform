package com.exportautomation.controller;

import com.exportautomation.dto.*;
import com.exportautomation.service.ProfileService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/profile")
@CrossOrigin(origins = "*")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse> getProfile() {
        UserProfileResponse profile = profileService.getProfile();
        return ResponseEntity.ok(ApiResponse.success("Profile retrieved successfully", profile));
    }

    @PutMapping("/firecrawl-key")
    public ResponseEntity<ApiResponse> updateFirecrawlKey(@Valid @RequestBody UpdateFirecrawlKeyRequest request) {
        UserProfileResponse profile = profileService.updateFirecrawlApiKey(request);
        return ResponseEntity.ok(ApiResponse.success("Firecrawl API key updated successfully", profile));
    }

    @PutMapping("/sending-email")
    public ResponseEntity<ApiResponse> updateSendingEmail(@Valid @RequestBody UpdateSendingEmailRequest request) {
        UserProfileResponse profile = profileService.updateSendingEmail(request);
        return ResponseEntity.ok(ApiResponse.success("Sending email updated successfully", profile));
    }

    @PutMapping("/gmail-app-password")
    public ResponseEntity<ApiResponse> updateGmailAppPassword(@Valid @RequestBody UpdateGmailAppPasswordRequest request) {
        UserProfileResponse profile = profileService.updateGmailAppPassword(request);
        return ResponseEntity.ok(ApiResponse.success("Gmail App Password updated successfully", profile));
    }

    @PutMapping("/email-settings")
    public ResponseEntity<ApiResponse> updateEmailSettings(@Valid @RequestBody UpdateEmailSettingsRequest request) {
        UserProfileResponse profile = profileService.updateEmailSettings(request);
        return ResponseEntity.ok(ApiResponse.success("Email sending settings updated successfully", profile));
    }
}
