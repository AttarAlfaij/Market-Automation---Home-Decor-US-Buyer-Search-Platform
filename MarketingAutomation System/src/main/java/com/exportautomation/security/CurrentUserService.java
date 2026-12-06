package com.exportautomation.security;

import com.exportautomation.entity.User;
import com.exportautomation.exception.CredentialValidationException;
import com.exportautomation.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class CurrentUserService {

    private final UserRepository userRepository;
    private final AesGcmEncryptionService encryptionService;

    public CurrentUserService(UserRepository userRepository,
                              AesGcmEncryptionService encryptionService) {
        this.userRepository = userRepository;
        this.encryptionService = encryptionService;
    }

    public UserPrincipal getCurrentPrincipal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof UserPrincipal principal)) {
            throw new AccessDeniedException("Authentication is required to access this resource");
        }
        return principal;
    }

    public Long getCurrentUserId() {
        return getCurrentPrincipal().getId();
    }

    public User getCurrentUser() {
        Long userId = getCurrentUserId();
        return getUserById(userId);
    }

    public User getUserById(Long userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new AccessDeniedException("Authenticated user account not found"));
    }

    public String getDecryptedFirecrawlApiKey(Long userId) {
        User user = getUserById(userId);
        String encrypted = user.getFirecrawlApiKeyEncrypted();
        if (encrypted == null || encrypted.isBlank()) {
            return null;
        }
        try {
            return encryptionService.decrypt(encrypted);
        } catch (IllegalStateException e) {
            throw new CredentialValidationException(
                    "Your stored Firecrawl API key could not be decrypted with the current APP_ENCRYPTION_KEY. "
                            + "Please re-enter and save your Firecrawl API key in Profile.");
        }
    }

    public SmtpCredentials getDecryptedSmtpCredentials(Long userId) {
        User user = getUserById(userId);
        String sendingEmail = user.getSendingEmail();
        String encryptedPassword = user.getGmailAppPasswordEncrypted();
        String appPassword = null;
        if (encryptedPassword != null && !encryptedPassword.isBlank()) {
            try {
                appPassword = encryptionService.decrypt(encryptedPassword);
            } catch (IllegalStateException e) {
                throw new CredentialValidationException(
                        "Your stored Gmail App Password could not be decrypted with the current APP_ENCRYPTION_KEY. "
                                + "Please re-enter and save your Gmail App Password in Profile.");
            }
        }
        return new SmtpCredentials(sendingEmail, appPassword);
    }

    public record SmtpCredentials(String sendingEmail, String gmailAppPassword) {}
}
