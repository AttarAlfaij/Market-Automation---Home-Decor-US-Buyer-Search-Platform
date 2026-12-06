package com.exportautomation.service;

import com.exportautomation.exception.CredentialValidationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.regex.Pattern;

@Service
public class CredentialValidationService {

    private static final Logger logger = LoggerFactory.getLogger(CredentialValidationService.class);
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final WebClient firecrawlWebClient;
    private final UserMailSenderFactory mailSenderFactory;
    private final boolean liveValidationEnabled;
    private final boolean strictLiveValidation;

    public CredentialValidationService(
            @Qualifier("firecrawlWebClient") WebClient firecrawlWebClient,
            UserMailSenderFactory mailSenderFactory,
            @Value("${app.credentials.live-validation:true}") boolean liveValidationEnabled,
            @Value("${app.credentials.strict-live-validation:false}") boolean strictLiveValidation) {
        this.firecrawlWebClient = firecrawlWebClient;
        this.mailSenderFactory = mailSenderFactory;
        this.liveValidationEnabled = liveValidationEnabled;
        this.strictLiveValidation = strictLiveValidation;
    }

    public String normalizeAndValidateEmail(String email, String fieldLabel) {
        if (email == null || email.isBlank()) {
            throw new CredentialValidationException(fieldLabel + " is required");
        }
        String normalized = email.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new CredentialValidationException(fieldLabel + " must be a valid email address");
        }
        return normalized;
    }

    public String validateFirecrawlFormat(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new CredentialValidationException("Firecrawl API key is required");
        }
        String trimmed = apiKey.trim();
        if (trimmed.length() < 8 || trimmed.chars().anyMatch(Character::isWhitespace)) {
            throw new CredentialValidationException("Firecrawl API key format is invalid");
        }
        return trimmed;
    }

    public String validateGmailAppPasswordFormat(String appPassword) {
        if (appPassword == null || appPassword.isBlank()) {
            throw new CredentialValidationException("Gmail App Password is required");
        }
        String trimmed = appPassword.trim();
        String compact = trimmed.replaceAll("\\s+", "");
        if (compact.length() < 8) {
            throw new CredentialValidationException("Gmail App Password must be at least 8 characters");
        }
        return trimmed;
    }

    public String validateFirecrawlKeyForUpdate(String apiKey) {
        String trimmed = validateFirecrawlFormat(apiKey);
        if (!liveValidationEnabled) {
            return trimmed;
        }
        try {
            HttpStatusCode status = firecrawlWebClient.get()
                    .uri("/v1/team/credit-usage")
                    .header("Authorization", "Bearer " + trimmed)
                    .exchangeToMono(resp -> resp.releaseBody().thenReturn(resp.statusCode()))
                    .onErrorResume(e -> {
                        logger.warn("Live Firecrawl key verification could not reach API: {}", e.getMessage());
                        return Mono.just(HttpStatus.SERVICE_UNAVAILABLE);
                    })
                    .block();

            if (status != null && (status.value() == 401 || status.value() == 403)) {
                throw new CredentialValidationException("Firecrawl API key was rejected as invalid or unauthorized");
            }
            if (strictLiveValidation && (status == null || !status.is2xxSuccessful())) {
                throw new CredentialValidationException("Unable to verify Firecrawl API key with Firecrawl service");
            }
        } catch (CredentialValidationException e) {
            throw e;
        } catch (Exception e) {
            logger.warn("Live Firecrawl key verification skipped due to connectivity error: {}", e.getMessage());
            if (strictLiveValidation) {
                throw new CredentialValidationException("Unable to verify Firecrawl API key");
            }
        }
        return trimmed;
    }

    public void validateSmtpCredentialsForUpdate(String sendingEmail, String appPassword) {
        String normalizedEmail = normalizeAndValidateEmail(sendingEmail, "Sending email address");
        String validatedPassword = validateGmailAppPasswordFormat(appPassword);
        if (!liveValidationEnabled) {
            return;
        }
        try {
            mailSenderFactory.testGmailConnection(normalizedEmail, validatedPassword);
        } catch (CredentialValidationException e) {
            String msg = e.getMessage() != null ? e.getMessage() : "";
            if (msg.contains("authentication failed") || strictLiveValidation) {
                throw e;
            }
            logger.warn("Live SMTP verification encountered connectivity issue (non-auth): {}", msg);
        }
    }
}
