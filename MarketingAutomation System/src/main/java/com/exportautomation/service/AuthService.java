package com.exportautomation.service;

import com.exportautomation.dto.*;
import com.exportautomation.entity.PasswordResetToken;
import com.exportautomation.entity.RefreshToken;
import com.exportautomation.entity.RevokedAccessToken;
import com.exportautomation.entity.User;
import com.exportautomation.exception.DuplicateResourceException;
import com.exportautomation.exception.InvalidTokenException;
import com.exportautomation.repository.PasswordResetTokenRepository;
import com.exportautomation.repository.RefreshTokenRepository;
import com.exportautomation.repository.RevokedAccessTokenRepository;
import com.exportautomation.repository.UserRepository;
import com.exportautomation.security.AesGcmEncryptionService;
import com.exportautomation.security.JwtService;
import com.exportautomation.security.UserPrincipal;
import io.jsonwebtoken.Claims;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger logger = LoggerFactory.getLogger(AuthService.class);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final RevokedAccessTokenRepository revokedAccessTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AesGcmEncryptionService encryptionService;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;
    private final CredentialValidationService credentialValidationService;
    private final PasswordResetEmailService passwordResetEmailService;
    private final long resetTokenExpirationMinutes;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            RevokedAccessTokenRepository revokedAccessTokenRepository,
            PasswordEncoder passwordEncoder,
            AesGcmEncryptionService encryptionService,
            JwtService jwtService,
            AuthenticationManager authenticationManager,
            CredentialValidationService credentialValidationService,
            PasswordResetEmailService passwordResetEmailService,
            @Value("${app.auth.reset-token-expiration-minutes:30}") long resetTokenExpirationMinutes) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.revokedAccessTokenRepository = revokedAccessTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.encryptionService = encryptionService;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
        this.credentialValidationService = credentialValidationService;
        this.passwordResetEmailService = passwordResetEmailService;
        this.resetTokenExpirationMinutes = resetTokenExpirationMinutes;
    }

    @Transactional
    public AuthResponse signup(SignupRequest request) {
        String loginEmail = credentialValidationService.normalizeAndValidateEmail(
                request.getLoginEmail(), "Login email");
        validatePasswordPair(request.getPassword(), request.getConfirmPassword());

        if (userRepository.existsByLoginEmailIgnoreCase(loginEmail)) {
            throw new DuplicateResourceException("An account with this login email already exists");
        }

        String firecrawlKey = credentialValidationService.validateFirecrawlFormat(request.getFirecrawlApiKey());
        String sendingEmail = credentialValidationService.normalizeAndValidateEmail(
                request.getSendingEmail(), "Sending email address");
        String gmailAppPassword = credentialValidationService.validateGmailAppPasswordFormat(
                request.getGmailAppPassword());

        User user = new User();
        user.setLoginEmail(loginEmail);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setFirecrawlApiKeyEncrypted(encryptionService.encrypt(firecrawlKey));
        user.setSendingEmail(sendingEmail);
        user.setGmailAppPasswordEncrypted(encryptionService.encrypt(gmailAppPassword));
        user.setEnabled(true);
        user.setLegacyOwner(false);

        User saved = userRepository.save(user);
        logger.info("Registered new user account id={} email={}", saved.getId(), saved.getLoginEmail());

        return issueTokenPair(saved, UUID.randomUUID().toString());
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String loginEmail = credentialValidationService.normalizeAndValidateEmail(
                request.getLoginEmail(), "Login email");

        Authentication auth = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(loginEmail, request.getPassword()));

        UserPrincipal principal = (UserPrincipal) auth.getPrincipal();
        User user = userRepository.findById(principal.getId())
                .orElseThrow(() -> new InvalidTokenException("User account not found"));

        logger.info("User logged in: id={} email={}", user.getId(), user.getLoginEmail());
        return issueTokenPair(user, UUID.randomUUID().toString());
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public AuthResponse refresh(RefreshTokenRequest request) {
        String rawToken = request.getRefreshToken() != null ? request.getRefreshToken().trim() : "";
        if (rawToken.isEmpty()) {
            throw new InvalidTokenException("Refresh token is required");
        }

        String tokenHash = AesGcmEncryptionService.sha256Hex(rawToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));

        LocalDateTime now = LocalDateTime.now();
        if (existing.isRevoked()) {
            // Replay / reuse detected: revoke the entire token family immediately.
            refreshTokenRepository.revokeFamily(existing.getFamilyId(), now);
            logger.warn("Refresh token reuse detected for userId={} familyId={}; family revoked",
                    existing.getUserId(), existing.getFamilyId());
            throw new InvalidTokenException("Refresh token has been revoked");
        }

        if (existing.isExpired()) {
            existing.setRevokedAt(now);
            refreshTokenRepository.save(existing);
            throw new InvalidTokenException("Refresh token has expired");
        }

        User user = userRepository.findById(existing.getUserId())
                .orElseThrow(() -> new InvalidTokenException("User account not found"));
        if (!user.isEnabled()) {
            refreshTokenRepository.revokeFamily(existing.getFamilyId(), now);
            throw new InvalidTokenException("User account is disabled");
        }

        String newRawRefreshToken = generateOpaqueToken();
        String newTokenHash = AesGcmEncryptionService.sha256Hex(newRawRefreshToken);

        existing.setRevokedAt(now);
        existing.setReplacedByTokenHash(newTokenHash);
        refreshTokenRepository.save(existing);

        RefreshToken replacement = buildRefreshToken(user.getId(), newTokenHash, existing.getFamilyId());
        refreshTokenRepository.save(replacement);

        String newAccessToken = jwtService.generateAccessToken(UserPrincipal.fromUser(user));
        return new AuthResponse(
                newAccessToken,
                newRawRefreshToken,
                jwtService.getAccessExpirationSeconds(),
                UserProfileResponse.fromUser(user)
        );
    }

    @Transactional
    public void logout(String refreshToken, String bearerAuthorizationHeader) {
        LocalDateTime now = LocalDateTime.now();

        if (refreshToken != null && !refreshToken.isBlank()) {
            String tokenHash = AesGcmEncryptionService.sha256Hex(refreshToken.trim());
            refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(rt ->
                    refreshTokenRepository.revokeFamily(rt.getFamilyId(), now));
        }

        if (bearerAuthorizationHeader != null && bearerAuthorizationHeader.startsWith("Bearer ")) {
            String accessToken = bearerAuthorizationHeader.substring(7).trim();
            if (!accessToken.isEmpty()) {
                try {
                    Claims claims = jwtService.parseAndValidateAccessToken(accessToken);
                    String jti = claims.getId();
                    Long userId = jwtService.extractUserId(claims);
                    if (jti != null && !revokedAccessTokenRepository.existsByJti(jti)) {
                        revokedAccessTokenRepository.save(
                                new RevokedAccessToken(jti, userId, jwtService.extractExpiration(claims)));
                    }
                    if (refreshToken == null || refreshToken.isBlank()) {
                        refreshTokenRepository.revokeAllForUser(userId, now);
                    }
                } catch (Exception ignored) {
                    // Expired or malformed token on logout is harmless
                }
            }
        }
    }

    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        String email = credentialValidationService.normalizeAndValidateEmail(request.getEmail(), "Email");
        userRepository.findByLoginEmailIgnoreCase(email).ifPresent(user -> {
            if (!user.isEnabled()) {
                return;
            }
            LocalDateTime now = LocalDateTime.now();
            passwordResetTokenRepository.invalidateAllForUser(user.getId(), now);

            String rawToken = generateOpaqueToken();
            PasswordResetToken resetToken = new PasswordResetToken();
            resetToken.setUserId(user.getId());
            resetToken.setTokenHash(AesGcmEncryptionService.sha256Hex(rawToken));
            resetToken.setExpiresAt(now.plusMinutes(resetTokenExpirationMinutes));
            passwordResetTokenRepository.save(resetToken);

            passwordResetEmailService.sendPasswordResetEmail(user.getLoginEmail(), rawToken);
        });
    }

    @Transactional(noRollbackFor = InvalidTokenException.class)
    public void resetPassword(ResetPasswordRequest request) {
        validatePasswordPair(request.getNewPassword(), request.getConfirmPassword());

        String rawToken = request.getToken() != null ? request.getToken().trim() : "";
        if (rawToken.isEmpty()) {
            throw new InvalidTokenException("Reset token is required");
        }

        String tokenHash = AesGcmEncryptionService.sha256Hex(rawToken);
        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidTokenException("Invalid or expired password reset token"));

        LocalDateTime now = LocalDateTime.now();
        if (resetToken.isUsed()) {
            throw new InvalidTokenException("Password reset token has already been used");
        }
        if (resetToken.isExpired()) {
            throw new InvalidTokenException("Password reset token has expired");
        }

        User user = userRepository.findById(resetToken.getUserId())
                .orElseThrow(() -> new InvalidTokenException("User account not found"));

        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);

        resetToken.setUsedAt(now);
        passwordResetTokenRepository.save(resetToken);

        // Invalidate all active refresh sessions after password reset
        refreshTokenRepository.revokeAllForUser(user.getId(), now);
        logger.info("Password reset completed for userId={}", user.getId());
    }

    private AuthResponse issueTokenPair(User user, String familyId) {
        String accessToken = jwtService.generateAccessToken(UserPrincipal.fromUser(user));
        String rawRefreshToken = generateOpaqueToken();
        String refreshHash = AesGcmEncryptionService.sha256Hex(rawRefreshToken);

        RefreshToken refreshToken = buildRefreshToken(user.getId(), refreshHash, familyId);
        refreshTokenRepository.save(refreshToken);

        return new AuthResponse(
                accessToken,
                rawRefreshToken,
                jwtService.getAccessExpirationSeconds(),
                UserProfileResponse.fromUser(user)
        );
    }

    private RefreshToken buildRefreshToken(Long userId, String tokenHash, String familyId) {
        RefreshToken rt = new RefreshToken();
        rt.setUserId(userId);
        rt.setTokenHash(tokenHash);
        rt.setFamilyId(familyId);
        rt.setExpiresAt(LocalDateTime.now().plusNanos(jwtService.getRefreshExpirationMs() * 1_000_000L));
        return rt;
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void validatePasswordPair(String password, String confirmPassword) {
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw new IllegalArgumentException("Password must be between 8 and 128 characters");
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        if (!hasLetter || !hasDigit) {
            throw new IllegalArgumentException("Password must contain at least one letter and one number");
        }
        if (confirmPassword == null || !password.equals(confirmPassword)) {
            throw new IllegalArgumentException("Password and confirm password do not match");
        }
    }
}
