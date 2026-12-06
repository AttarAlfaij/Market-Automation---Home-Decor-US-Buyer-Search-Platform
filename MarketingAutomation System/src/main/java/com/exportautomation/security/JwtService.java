package com.exportautomation.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class JwtService {

    private final String configuredSecret;
    private final long accessExpirationMs;
    private final long refreshExpirationMs;

    public JwtService(
            @Value("${app.jwt.secret:}") String configuredSecret,
            @Value("${app.jwt.access-expiration-ms:900000}") long accessExpirationMs,
            @Value("${app.jwt.refresh-expiration-ms:604800000}") long refreshExpirationMs) {
        this.configuredSecret = configuredSecret;
        this.accessExpirationMs = accessExpirationMs;
        this.refreshExpirationMs = refreshExpirationMs;
    }

    public String generateAccessToken(UserPrincipal user) {
        Instant now = Instant.now();
        Instant expiry = now.plusMillis(accessExpirationMs);
        String jti = UUID.randomUUID().toString();

        return Jwts.builder()
                .id(jti)
                .subject(String.valueOf(user.getId()))
                .claim("email", user.getLoginEmail())
                .claim("type", "ACCESS")
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(resolveSigningKey())
                .compact();
    }

    public Claims parseAndValidateAccessToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(resolveSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();

        String type = claims.get("type", String.class);
        if (!"ACCESS".equals(type)) {
            throw new IllegalArgumentException("Invalid token type");
        }
        return claims;
    }

    public Long extractUserId(Claims claims) {
        return Long.parseLong(claims.getSubject());
    }

    public LocalDateTime extractExpiration(Claims claims) {
        return LocalDateTime.ofInstant(claims.getExpiration().toInstant(), ZoneId.systemDefault());
    }

    public long getAccessExpirationSeconds() {
        return accessExpirationMs / 1000L;
    }

    public long getRefreshExpirationMs() {
        return refreshExpirationMs;
    }

    private SecretKey resolveSigningKey() {
        String raw = configuredSecret;
        if (raw == null || raw.isBlank()) {
            raw = System.getenv("JWT_SECRET");
        }
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException(
                    "JWT signing secret is not configured. Set the JWT_SECRET environment variable (at least 32 bytes / 256 bits).");
        }

        String trimmed = raw.trim();
        byte[] keyBytes = null;
        if (trimmed.matches("^[0-9a-fA-F]{64,}$")) {
            keyBytes = HexFormat.of().parseHex(trimmed);
        } else {
            try {
                byte[] decoded = Base64.getDecoder().decode(trimmed);
                if (decoded.length >= 32) {
                    keyBytes = decoded;
                }
            } catch (IllegalArgumentException ignored) {
                // fallback to UTF-8 bytes if >= 32 bytes
            }
            if (keyBytes == null) {
                byte[] utf8 = trimmed.getBytes(StandardCharsets.UTF_8);
                if (utf8.length >= 32) {
                    keyBytes = utf8;
                }
            }
        }

        if (keyBytes == null || keyBytes.length < 32) {
            throw new IllegalStateException(
                    "Invalid JWT_SECRET: key material must be at least 256 bits (32 bytes).");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
