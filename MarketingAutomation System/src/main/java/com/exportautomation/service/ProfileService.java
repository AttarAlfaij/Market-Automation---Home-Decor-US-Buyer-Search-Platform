package com.exportautomation.service;

import com.exportautomation.dto.*;
import com.exportautomation.entity.User;
import com.exportautomation.exception.CredentialValidationException;
import com.exportautomation.repository.UserRepository;
import com.exportautomation.security.AesGcmEncryptionService;
import com.exportautomation.security.CurrentUserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {

    private final CurrentUserService currentUserService;
    private final UserRepository userRepository;
    private final AesGcmEncryptionService encryptionService;
    private final CredentialValidationService credentialValidationService;

    public ProfileService(CurrentUserService currentUserService,
                          UserRepository userRepository,
                          AesGcmEncryptionService encryptionService,
                          CredentialValidationService credentialValidationService) {
        this.currentUserService = currentUserService;
        this.userRepository = userRepository;
        this.encryptionService = encryptionService;
        this.credentialValidationService = credentialValidationService;
    }

    public UserProfileResponse getProfile() {
        User user = currentUserService.getCurrentUser();
        return UserProfileResponse.fromUser(user);
    }

    @Transactional
    public UserProfileResponse updateFirecrawlApiKey(UpdateFirecrawlKeyRequest request) {
        User user = currentUserService.getCurrentUser();
        String validatedKey = credentialValidationService.validateFirecrawlKeyForUpdate(request.getFirecrawlApiKey());
        user.setFirecrawlApiKeyEncrypted(encryptionService.encrypt(validatedKey));
        User saved = userRepository.save(user);
        return UserProfileResponse.fromUser(saved);
    }

    @Transactional
    public UserProfileResponse updateSendingEmail(UpdateSendingEmailRequest request) {
        User user = currentUserService.getCurrentUser();
        String normalizedSendingEmail = credentialValidationService.normalizeAndValidateEmail(
                request.getSendingEmail(), "Sending email address");

        if (request.getGmailAppPassword() != null && !request.getGmailAppPassword().isBlank()) {
            String validatedPassword = credentialValidationService.validateGmailAppPasswordFormat(
                    request.getGmailAppPassword());
            credentialValidationService.validateSmtpCredentialsForUpdate(normalizedSendingEmail, validatedPassword);
            user.setGmailAppPasswordEncrypted(encryptionService.encrypt(validatedPassword));
        }

        user.setSendingEmail(normalizedSendingEmail);
        User saved = userRepository.save(user);
        return UserProfileResponse.fromUser(saved);
    }

    @Transactional
    public UserProfileResponse updateGmailAppPassword(UpdateGmailAppPasswordRequest request) {
        User user = currentUserService.getCurrentUser();
        if (user.getSendingEmail() == null || user.getSendingEmail().isBlank()) {
            throw new CredentialValidationException(
                    "Set a sending email address before updating your Gmail App Password");
        }
        String validatedPassword = credentialValidationService.validateGmailAppPasswordFormat(
                request.getGmailAppPassword());
        credentialValidationService.validateSmtpCredentialsForUpdate(user.getSendingEmail(), validatedPassword);

        user.setGmailAppPasswordEncrypted(encryptionService.encrypt(validatedPassword));
        User saved = userRepository.save(user);
        return UserProfileResponse.fromUser(saved);
    }

    @Transactional
    public UserProfileResponse updateEmailSettings(UpdateEmailSettingsRequest request) {
        User user = currentUserService.getCurrentUser();
        String normalizedSendingEmail = credentialValidationService.normalizeAndValidateEmail(
                request.getSendingEmail(), "Sending email address");
        String validatedPassword = credentialValidationService.validateGmailAppPasswordFormat(
                request.getGmailAppPassword());

        credentialValidationService.validateSmtpCredentialsForUpdate(normalizedSendingEmail, validatedPassword);

        user.setSendingEmail(normalizedSendingEmail);
        user.setGmailAppPasswordEncrypted(encryptionService.encrypt(validatedPassword));
        User saved = userRepository.save(user);
        return UserProfileResponse.fromUser(saved);
    }
}
