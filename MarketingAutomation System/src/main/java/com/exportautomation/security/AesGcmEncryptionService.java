package com.exportautomation.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Authenticated encryption at rest using AES-256-GCM.
 * Encryption key MUST be supplied via the APP_ENCRYPTION_KEY environment variable
 * (32-byte Base64 or 64-char hex string). Never hardcoded in source or database.
 */
@Service
public class AesGcmEncryptionService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final String VERSION_PREFIX = "v1:";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final SecureRandom secureRandom = new SecureRandom();
    private final String configuredKey;

    public AesGcmEncryptionService(@Value("${app.security.encryption-key:}") String configuredKey) {
        this.configuredKey = configuredKey;
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            throw new IllegalArgumentException("Secret value to encrypt must not be empty");
        }
        SecretKey key = resolveSecretKey();
        try {
            byte[] iv = new byte[IV_LENGTH_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);

            return VERSION_PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt sensitive credential", e);
        }
    }

    public String decrypt(String encryptedValue) {
        if (encryptedValue == null || encryptedValue.isBlank()) {
            return null;
        }
        if (!encryptedValue.startsWith(VERSION_PREFIX)) {
            throw new IllegalStateException("Unsupported encrypted credential format");
        }
        SecretKey key = resolveSecretKey();
        try {
            byte[] combined = Base64.getDecoder().decode(encryptedValue.substring(VERSION_PREFIX.length()));
            if (combined.length <= IV_LENGTH_BYTES) {
                throw new IllegalStateException("Corrupted encrypted credential payload");
            }
            byte[] iv = Arrays.copyOfRange(combined, 0, IV_LENGTH_BYTES);
            byte[] ciphertext = Arrays.copyOfRange(combined, IV_LENGTH_BYTES, combined.length);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] plaintextBytes = cipher.doFinal(ciphertext);
            return new String(plaintextBytes, StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to decrypt sensitive credential (invalid key or tampered ciphertext)", e);
        }
    }

    public boolean isKeyConfigured() {
        try {
            resolveSecretKey();
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    public static String sha256Hex(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private SecretKey resolveSecretKey() {
        String raw = configuredKey;
        if (raw == null || raw.isBlank()) {
            raw = System.getenv("APP_ENCRYPTION_KEY");
        }
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(
                    "Encryption key not configured. Set the APP_ENCRYPTION_KEY environment variable to a 32-byte Base64 or 64-char hex key.");
        }

        String trimmed = raw.trim();
        byte[] keyBytes = null;
        if (trimmed.matches("^[0-9a-fA-F]{64}$")) {
            keyBytes = HexFormat.of().parseHex(trimmed);
        } else {
            try {
                byte[] decoded = Base64.getDecoder().decode(trimmed);
                if (decoded.length == 32) {
                    keyBytes = decoded;
                }
            } catch (IllegalArgumentException ignored) {
                // fall through to validation error
            }
        }

        if (keyBytes == null || keyBytes.length != 32) {
            throw new IllegalStateException(
                    "Invalid APP_ENCRYPTION_KEY format: expected a 256-bit (32-byte) Base64 string or 64-character hex string.");
        }
        return new SecretKeySpec(keyBytes, "AES");
    }
}
