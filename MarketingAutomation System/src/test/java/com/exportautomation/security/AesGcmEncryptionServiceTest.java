package com.exportautomation.security;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class AesGcmEncryptionServiceTest {

    private static final String TEST_KEY_BASE64 =
            Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());

    @Test
    void encryptAndDecryptRoundTripUsesUniqueRandomIvs() {
        AesGcmEncryptionService service = new AesGcmEncryptionService(TEST_KEY_BASE64);
        String secret = "fc-test-api-key-123456";

        String enc1 = service.encrypt(secret);
        String enc2 = service.encrypt(secret);

        assertNotNull(enc1);
        assertTrue(enc1.startsWith("v1:"));
        assertNotEquals(secret, enc1);
        assertNotEquals(enc1, enc2, "Each encryption must use a fresh random IV");
        assertEquals(secret, service.decrypt(enc1));
        assertEquals(secret, service.decrypt(enc2));
    }

    @Test
    void tamperedCiphertextIsRejectedByGcmTag() {
        AesGcmEncryptionService service = new AesGcmEncryptionService(TEST_KEY_BASE64);
        String encrypted = service.encrypt("abcd efgh ijkl mnop");
        char last = encrypted.charAt(encrypted.length() - 1);
        String tampered = encrypted.substring(0, encrypted.length() - 1) + (last == 'A' ? 'B' : 'A');

        assertThrows(IllegalStateException.class, () -> service.decrypt(tampered));
    }

    @Test
    void missingEncryptionKeyFailsExplicitly() {
        AesGcmEncryptionService service = new AesGcmEncryptionService("");
        assertFalse(service.isKeyConfigured());
        assertThrows(IllegalStateException.class, () -> service.encrypt("secret-value"));
    }
}
