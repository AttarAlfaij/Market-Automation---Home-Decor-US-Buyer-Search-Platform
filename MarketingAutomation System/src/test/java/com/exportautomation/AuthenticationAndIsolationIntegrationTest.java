package com.exportautomation;

import com.exportautomation.config.DemoAccountAndLegacyMigrationInitializer;
import com.exportautomation.entity.*;
import com.exportautomation.exception.CredentialValidationException;
import com.exportautomation.repository.*;
import com.exportautomation.security.AesGcmEncryptionService;
import com.exportautomation.security.JwtService;
import com.exportautomation.security.UserPrincipal;
import com.exportautomation.service.CredentialValidationService;
import com.exportautomation.service.EmailDiscoveryService;
import com.exportautomation.service.FirecrawlBuyerSearchService;
import com.exportautomation.service.PasswordResetEmailService;
import com.exportautomation.service.UserMailSenderFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:auth_test_db;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.MySQLDialect",
        "spring.jpa.show-sql=false",
        "app.jwt.secret=TestJwtSecretKeyThatIsDefinitelyMoreThan32BytesLong!",
        "app.jwt.access-expiration-ms=900000",
        "app.jwt.refresh-expiration-ms=604800000",
        "app.security.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "app.demo.email=alfaijattar786@gmail.com",
        "app.demo.password=DemoPass123!",
        "app.demo.init-enabled=false",
        "app.credentials.live-validation=false",
        "firecrawl.api.key=fc-legacy-demo-key-9999",
        "mail.from=alfaijattar786@gmail.com",
        "spring.mail.username=alfaijattar786@gmail.com",
        "spring.mail.password=legacy app pass word",
        "mail.imap.enabled=false"
})
class AuthenticationAndIsolationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    private RevokedAccessTokenRepository revokedAccessTokenRepository;

    @Autowired
    private BuyerRepository buyerRepository;

    @Autowired
    private CampaignRepository campaignRepository;

    @Autowired
    private EmailLogRepository emailLogRepository;

    @Autowired
    private CampaignResponseRepository campaignResponseRepository;

    @Autowired
    private LeadRepository leadRepository;

    @Autowired
    private CampaignRecipientExclusionRepository exclusionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AesGcmEncryptionService encryptionService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FirecrawlBuyerSearchService firecrawlBuyerSearchService;

    @Autowired
    private EmailDiscoveryService emailDiscoveryService;

    @MockBean
    private PasswordResetEmailService passwordResetEmailService;

    @MockBean
    private UserMailSenderFactory userMailSenderFactory;

    @SpyBean
    private CredentialValidationService credentialValidationService;

    @BeforeEach
    void cleanDatabase() {
        revokedAccessTokenRepository.deleteAll();
        passwordResetTokenRepository.deleteAll();
        refreshTokenRepository.deleteAll();
        exclusionRepository.deleteAll();
        campaignResponseRepository.deleteAll();
        emailLogRepository.deleteAll();
        leadRepository.deleteAll();
        campaignRepository.deleteAll();
        buyerRepository.deleteAll();
        userRepository.deleteAll();
        reset(passwordResetEmailService, userMailSenderFactory, credentialValidationService);
    }

    @Test
    void signupLoginJwtAuthenticationAndCredentialProtection() throws Exception {
        // Unauthenticated requests to protected endpoints must fail with 401
        mockMvc.perform(get("/api/buyers")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/campaigns")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/profile")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/leads")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/email/tracking-stats")).andExpect(status().isUnauthorized());

        // Public health check works without auth
        mockMvc.perform(get("/api/health")).andExpect(status().isOk());

        // Validation: mismatched password fails
        Map<String, Object> badSignup = signupPayload(
                "alice@example.com", "Password123", "Different123",
                "fc-alice-key-1234", "alice-sender@gmail.com", "abcd efgh ijkl mnop");
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(badSignup)))
                .andExpect(status().isBadRequest());

        // Valid signup succeeds and does NOT leak secrets in JSON
        Map<String, Object> aliceSignup = signupPayload(
                "Alice@Example.com", "Password123", "Password123",
                "fc-alice-key-1234", "alice-sender@gmail.com", "aaaa bbbb cccc dddd");
        MvcResult signupResult = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(aliceSignup)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.loginEmail").value("alice@example.com"))
                .andExpect(jsonPath("$.data.user.sendingEmail").value("alice-sender@gmail.com"))
                .andExpect(jsonPath("$.data.user.firecrawlApiKeyConfigured").value(true))
                .andExpect(jsonPath("$.data.user.gmailAppPasswordConfigured").value(true))
                .andReturn();

        String signupBody = signupResult.getResponse().getContentAsString();
        assertFalse(signupBody.contains("fc-alice-key-1234"), "Firecrawl key must never appear in API response");
        assertFalse(signupBody.contains("aaaa bbbb cccc dddd"), "Gmail App Password must never appear in API response");
        assertFalse(signupBody.contains("Password123"), "Password must never appear in API response");

        // Verify stored DB values are BCrypt-hashed & AES-GCM-encrypted
        User alice = userRepository.findByLoginEmailIgnoreCase("alice@example.com").orElseThrow();
        assertNotEquals("Password123", alice.getPasswordHash());
        assertTrue(passwordEncoder.matches("Password123", alice.getPasswordHash()));
        assertTrue(alice.getFirecrawlApiKeyEncrypted().startsWith("v1:"));
        assertTrue(alice.getGmailAppPasswordEncrypted().startsWith("v1:"));
        assertEquals("fc-alice-key-1234", encryptionService.decrypt(alice.getFirecrawlApiKeyEncrypted()));
        assertEquals("aaaa bbbb cccc dddd", encryptionService.decrypt(alice.getGmailAppPasswordEncrypted()));

        // Duplicate email registration rejected with 409 Conflict
        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(aliceSignup)))
                .andExpect(status().isConflict());

        // Invalid login fails with 401
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "loginEmail", "alice@example.com",
                                "password", "WrongPass123"))))
                .andExpect(status().isUnauthorized());

        // Valid login succeeds
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "loginEmail", "alice@example.com",
                                "password", "Password123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andReturn();

        String accessToken = objectMapper.readTree(loginResult.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        // Authenticated request works
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.loginEmail").value("alice@example.com"));

        // Tampered JWT fails with 401
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken + "tampered"))
                .andExpect(status().isUnauthorized());

        // Expired JWT fails with 401
        String expiredJwt = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(alice.getId()))
                .claim("email", alice.getLoginEmail())
                .claim("type", "ACCESS")
                .issuedAt(Date.from(Instant.now().minusSeconds(3600)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor("TestJwtSecretKeyThatIsDefinitelyMoreThan32BytesLong!".getBytes(StandardCharsets.UTF_8)))
                .compact();
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwt))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshTokenRotationReuseDetectionAndLogoutInvalidation() throws Exception {
        AuthTokens tokens = signupAndGetTokens(
                "bob@example.com", "Secret123", "fc-bob-key-1111", "bob-mail@gmail.com", "bbbb cccc dddd eeee");

        // Rotate refresh token
        MvcResult refreshRes = mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", tokens.refreshToken))))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode rotatedData = objectMapper.readTree(refreshRes.getResponse().getContentAsString()).path("data");
        String newAccess = rotatedData.path("accessToken").asText();
        String newRefresh = rotatedData.path("refreshToken").asText();
        assertNotEquals(tokens.refreshToken, newRefresh);

        // Reuse of old refresh token must fail AND revoke the whole family
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", tokens.refreshToken))))
                .andExpect(status().isUnauthorized());

        // Newly issued token from that compromised family must now ALSO be rejected
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", newRefresh))))
                .andExpect(status().isUnauthorized());

        // Fresh login, then logout must invalidate both access token (jti) and refresh token
        AuthTokens fresh = loginAndGetTokens("bob@example.com", "Secret123");
        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", fresh.refreshToken))))
                .andExpect(status().isOk());

        // Logged-out access token rejected
        mockMvc.perform(get("/api/profile")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + fresh.accessToken))
                .andExpect(status().isUnauthorized());

        // Logged-out refresh token rejected
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", fresh.refreshToken))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void forgotAndResetPasswordSingleUseAndExpiration() throws Exception {
        signupAndGetTokens(
                "carol@example.com", "OldPass123", "fc-carol-key-1234", "carol@gmail.com", "cccc dddd eeee ffff");

        // Forgot password for unknown email returns generic 200 without sending email
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "nobody@example.com"))))
                .andExpect(status().isOk());
        verify(passwordResetEmailService, never()).sendPasswordResetEmail(eq("nobody@example.com"), anyString());

        // Forgot password for existing user dispatches reset token
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "carol@example.com"))))
                .andExpect(status().isOk());

        ArgumentCaptor<String> tokenCaptor = ArgumentCaptor.forClass(String.class);
        verify(passwordResetEmailService).sendPasswordResetEmail(eq("carol@example.com"), tokenCaptor.capture());
        String rawResetToken = tokenCaptor.getValue();
        assertNotNull(rawResetToken);

        // Reset password succeeds
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", rawResetToken,
                                "newPassword", "NewPass456",
                                "confirmPassword", "NewPass456"))))
                .andExpect(status().isOk());

        // Old password rejected, new password works
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "loginEmail", "carol@example.com",
                                "password", "OldPass123"))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "loginEmail", "carol@example.com",
                                "password", "NewPass456"))))
                .andExpect(status().isOk());

        // Reusing single-use reset token fails
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", rawResetToken,
                                "newPassword", "Another789",
                                "confirmPassword", "Another789"))))
                .andExpect(status().isUnauthorized());

        // Expired reset token fails
        User carol = userRepository.findByLoginEmailIgnoreCase("carol@example.com").orElseThrow();
        PasswordResetToken expired = new PasswordResetToken();
        expired.setUserId(carol.getId());
        expired.setTokenHash(AesGcmEncryptionService.sha256Hex("expired-raw-token"));
        expired.setExpiresAt(LocalDateTime.now().minusMinutes(5));
        passwordResetTokenRepository.save(expired);

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", "expired-raw-token",
                                "newPassword", "Another789",
                                "confirmPassword", "Another789"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileUpdatesKeepLoginAndSendingEmailIndependentAndValidateCredentials() throws Exception {
        AuthTokens tokens = signupAndGetTokens(
                "dave-login@example.com", "Pass1234", "fc-dave-key-1111", "dave-send@gmail.com", "dddd eeee ffff gggg");

        // Update sending email independently of loginEmail
        mockMvc.perform(put("/api/profile/sending-email")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("sendingEmail", "dave-custom@gmail.com"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.loginEmail").value("dave-login@example.com"))
                .andExpect(jsonPath("$.data.sendingEmail").value("dave-custom@gmail.com"));

        // Login still uses original loginEmail
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "loginEmail", "dave-login@example.com",
                                "password", "Pass1234"))))
                .andExpect(status().isOk());

        // Credential validation failure prevents saving invalid Firecrawl key
        doThrow(new CredentialValidationException("Firecrawl API key was rejected as invalid or unauthorized"))
                .when(credentialValidationService).validateFirecrawlKeyForUpdate("fc-invalid-key");

        mockMvc.perform(put("/api/profile/firecrawl-key")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("firecrawlApiKey", "fc-invalid-key"))))
                .andExpect(status().isBadRequest());

        User dave = userRepository.findByLoginEmailIgnoreCase("dave-login@example.com").orElseThrow();
        assertEquals("fc-dave-key-1111", encryptionService.decrypt(dave.getFirecrawlApiKeyEncrypted()));

        // Valid Firecrawl key update persists encrypted
        mockMvc.perform(put("/api/profile/firecrawl-key")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("firecrawlApiKey", "fc-dave-new-2222"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.firecrawlApiKeyConfigured").value(true));

        dave = userRepository.findByLoginEmailIgnoreCase("dave-login@example.com").orElseThrow();
        assertEquals("fc-dave-new-2222", encryptionService.decrypt(dave.getFirecrawlApiKeyEncrypted()));

        // Update Gmail App Password
        mockMvc.perform(put("/api/profile/gmail-app-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokens.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("gmailAppPassword", "zzzz yyyy xxxx wwww"))))
                .andExpect(status().isOk());

        dave = userRepository.findByLoginEmailIgnoreCase("dave-login@example.com").orElseThrow();
        assertEquals("zzzz yyyy xxxx wwww", encryptionService.decrypt(dave.getGmailAppPasswordEncrypted()));
    }

    @Test
    void demoAccountLegacyBackfillRunsOnceAndNewUsersRemainIsolated() throws Exception {
        // Simulate pre-migration legacy schema with nullable user_id and app_migration_state table
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS app_migration_state ("
                + "migration_key VARCHAR(100) PRIMARY KEY, "
                + "executed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, "
                + "notes VARCHAR(500))");
        jdbcTemplate.execute("DELETE FROM app_migration_state");

        // Temporarily drop NOT NULL in H2 to simulate legacy rows with user_id = NULL
        jdbcTemplate.execute("ALTER TABLE buyers ALTER COLUMN user_id BIGINT NULL");
        jdbcTemplate.execute("ALTER TABLE campaigns ALTER COLUMN user_id BIGINT NULL");
        jdbcTemplate.execute("ALTER TABLE email_logs ALTER COLUMN user_id BIGINT NULL");
        jdbcTemplate.execute("ALTER TABLE campaign_responses ALTER COLUMN user_id BIGINT NULL");
        jdbcTemplate.execute("ALTER TABLE leads ALTER COLUMN user_id BIGINT NULL");
        jdbcTemplate.execute("ALTER TABLE campaign_recipient_exclusions ALTER COLUMN user_id BIGINT NULL");

        jdbcTemplate.update("INSERT INTO buyers (buyer_name, company_name, email, website, country, product_name, email_status) "
                + "VALUES ('Legacy Buyer', 'Legacy Corp', 'legacy@corp.com', 'https://legacy.example', 'USA', 'Singing Bowls', 'NOT_SENT')");
        jdbcTemplate.update("INSERT INTO campaigns (campaign_name, subject, email_body, sender_name, sender_company, sender_email) "
                + "VALUES ('Legacy Campaign', 'Legacy Subject', 'Hello', 'Alfaiz', 'Export Co', 'alfaijattar786@gmail.com')");
        jdbcTemplate.update("INSERT INTO leads (buyer_name, company_name, email, lead_status) "
                + "VALUES ('Legacy Lead', 'Legacy Lead Co', 'lead@legacy.com', 'NEW')");

        DemoAccountAndLegacyMigrationInitializer initializer = new DemoAccountAndLegacyMigrationInitializer(
                userRepository,
                passwordEncoder,
                encryptionService,
                jdbcTemplate,
                "alfaijattar786@gmail.com",
                "DemoPass123!",
                "fc-legacy-demo-key-9999",
                "alfaijattar786@gmail.com",
                "alfaijattar786@gmail.com",
                "legacy app pass word"
        );
        initializer.initializeDemoAccountAndBackfillLegacyData();

        // Demo user can log in and see all legacy records
        AuthTokens demoTokens = loginAndGetTokens("alfaijattar786@gmail.com", "DemoPass123!");
        mockMvc.perform(get("/api/buyers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demoTokens.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].email").value("legacy@corp.com"));

        mockMvc.perform(get("/api/campaigns")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demoTokens.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].campaignName").value("Legacy Campaign"));

        mockMvc.perform(get("/api/leads")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + demoTokens.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        // Demo user's encrypted credentials were migrated from application.properties
        User demoUser = userRepository.findByLoginEmailIgnoreCase("alfaijattar786@gmail.com").orElseThrow();
        assertEquals("fc-legacy-demo-key-9999", encryptionService.decrypt(demoUser.getFirecrawlApiKeyEncrypted()));
        assertEquals("legacy app pass word", encryptionService.decrypt(demoUser.getGmailAppPasswordEncrypted()));

        // Newly registered user sees ZERO legacy records
        AuthTokens newUserTokens = signupAndGetTokens(
                "fresh@example.com", "FreshPass123", "fc-fresh-key-1234", "fresh@gmail.com", "ffff gggg hhhh iiii");
        mockMvc.perform(get("/api/buyers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newUserTokens.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get("/api/campaigns")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newUserTokens.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // Running initializer again must NOT overwrite or reassign anything
        initializer.initializeDemoAccountAndBackfillLegacyData();
        assertEquals(1, buyerRepository.findByUserId(demoUser.getId()).size());
    }

    @Test
    void userToUserIsolationAndDynamicPerUserFirecrawlAndSmtpCredentials() throws Exception {
        AuthTokens userA = signupAndGetTokens(
                "usera@example.com", "UserAPass1", "fc-user-a-secret-key", "usera-smtp@gmail.com", "usera app pass 1");
        AuthTokens userB = signupAndGetTokens(
                "userb@example.com", "UserBPass1", "fc-user-b-secret-key", "userb-smtp@gmail.com", "userb app pass 2");

        // User A creates a buyer & campaign
        MvcResult buyerRes = mockMvc.perform(post("/api/buyers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userA.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "buyerName", "Buyer One",
                                "companyName", "Acme Bowls",
                                "email", "shared-contact@acme.com",
                                "country", "USA",
                                "productName", "Singing Bowls"))))
                .andExpect(status().isCreated())
                .andReturn();
        long buyerAId = objectMapper.readTree(buyerRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // User B can independently create a buyer with the SAME email address (isolated per user)
        mockMvc.perform(post("/api/buyers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "buyerName", "Buyer One For B",
                                "companyName", "Acme Bowls",
                                "email", "shared-contact@acme.com",
                                "country", "USA",
                                "productName", "Singing Bowls"))))
                .andExpect(status().isCreated());

        // User A creates a campaign
        String campaignJson = objectMapper.writeValueAsString(Map.of(
                "campaignName", "User A Campaign",
                "emailSubject", "Hello {{buyerName}}",
                "emailBody", "Export offer for {{companyName}}",
                "senderName", "Alice",
                "senderCompany", "Alice Exports",
                "senderEmail", "usera-smtp@gmail.com",
                "sendingLimit", 10,
                "delayBetweenEmails", 0));

        MvcResult campRes = mockMvc.perform(multipart("/api/campaigns")
                        .file(new org.springframework.mock.web.MockMultipartFile(
                                "campaign", "", MediaType.APPLICATION_JSON_VALUE, campaignJson.getBytes(StandardCharsets.UTF_8)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userA.accessToken))
                .andExpect(status().isCreated())
                .andReturn();
        long campaignAId = objectMapper.readTree(campRes.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // User B cannot access or mutate User A's buyer or campaign (403 Forbidden)
        mockMvc.perform(get("/api/buyers/" + buyerAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/buyers/" + buyerAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/campaigns/" + campaignAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/campaigns/" + campaignAId + "/recipients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/campaigns/" + campaignAId + "/send/" + buyerAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/email-discovery/discover")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("buyerIds", List.of(buyerAId)))))
                .andExpect(status().isForbidden());

        // Verify User-specific SMTP credentials during EmailService workflows
        JavaMailSender mockMailSenderA = mock(JavaMailSender.class);
        when(mockMailSenderA.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
        when(userMailSenderFactory.createGmailSender("usera-smtp@gmail.com", "usera app pass 1"))
                .thenReturn(mockMailSenderA);

        mockMvc.perform(post("/api/email/test")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userA.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "campaignId", campaignAId,
                                "recipientEmail", "preview@buyer.com",
                                "buyerName", "Preview",
                                "companyName", "Preview Co"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/campaigns/" + campaignAId + "/send/" + buyerAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userA.accessToken))
                .andExpect(status().isOk());

        verify(userMailSenderFactory, times(2)).createGmailSender("usera-smtp@gmail.com", "usera app pass 1");
        verify(userMailSenderFactory, never()).createGmailSender("userb-smtp@gmail.com", "userb app pass 2");
        verify(mockMailSenderA, times(2)).send(any(MimeMessage.class));

        // Verify User A's email tracking stats show 2 SENT, while User B's tracking stats show 0 SENT
        mockMvc.perform(get("/api/email/tracking-stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userA.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.successful").value(2));

        mockMvc.perform(get("/api/email/tracking-stats")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.successful").value(0));

        // Verify FirecrawlBuyerSearchService dynamically uses each user's own encrypted Firecrawl API key
        // and runs the full buyer search -> verification -> DB save workflow in user isolation
        List<String> capturedAuthHeaders = Collections.synchronizedList(new ArrayList<>());
        Field wcField = FirecrawlBuyerSearchService.class.getDeclaredField("webClient");
        wcField.setAccessible(true);
        Object originalWc = wcField.get(firecrawlBuyerSearchService);

        Field edWcField = EmailDiscoveryService.class.getDeclaredField("webClient");
        edWcField.setAccessible(true);
        Object originalEdWc = edWcField.get(emailDiscoveryService);
        try {
            String fakeHtml = "<html><head><title>Acme Bowls Store</title></head><body>"
                    + "<h1>Acme Bowls Store</h1>"
                    + "<p>We sell singing bowls wholesale and retail. Visit our shop in Austin, Texas, USA.</p>"
                    + "<p>Contact us at <a href=\"mailto:sales@acme-bowls.example\">sales@acme-bowls.example</a></p>"
                    + "</body></html>";
            ExchangeFunction fakeSiteExchange = (ClientRequest req) -> Mono.just(
                    ClientResponse.create(HttpStatus.OK)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_HTML_VALUE)
                            .body(fakeHtml)
                            .build());
            edWcField.set(emailDiscoveryService, WebClient.builder().exchangeFunction(fakeSiteExchange).build());

            String firecrawlBody = "{\"success\":true,\"data\":{\"web\":[{\"url\":\"https://acme-bowls.example/singing-bowls\","
                    + "\"title\":\"Singing Bowls | Acme Bowls Store\","
                    + "\"description\":\"Shop singing bowls at Acme Bowls Store in Austin, Texas\"}]}}";
            ExchangeFunction recordingExchange = (ClientRequest req) -> {
                capturedAuthHeaders.add(req.headers().getFirst(HttpHeaders.AUTHORIZATION));
                return Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                        .body(firecrawlBody)
                        .build());
            };
            wcField.set(firecrawlBuyerSearchService, WebClient.builder().exchangeFunction(recordingExchange).build());

            mockMvc.perform(post("/api/buyers/search-usa")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userA.accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "productName", "Singing Bowls",
                                    "resultLimit", 1,
                                    "country", "USA"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalSaved").value(1));

            assertFalse(capturedAuthHeaders.isEmpty());
            assertTrue(capturedAuthHeaders.stream().allMatch("Bearer fc-user-a-secret-key"::equals));

            // Same website returned for User B must NOT be blocked by User A's DB and must use User B's key
            capturedAuthHeaders.clear();
            mockMvc.perform(post("/api/buyers/search-usa")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + userB.accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "productName", "Singing Bowls",
                                    "resultLimit", 1,
                                    "country", "USA"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalSaved").value(1));

            assertFalse(capturedAuthHeaders.isEmpty());
            assertTrue(capturedAuthHeaders.stream().allMatch("Bearer fc-user-b-secret-key"::equals));
        } finally {
            wcField.set(firecrawlBuyerSearchService, originalWc);
            edWcField.set(emailDiscoveryService, originalEdWc);
        }
    }

    @Test
    void staticFrontendAssetsAndUpdatedProfileCredentialsFlow() throws Exception {
        // Static assets must load without auth and must never embed hardcoded credentials
        String[] paths = {"/index.html", "/js/api.js", "/js/auth.js", "/js/profile.js", "/js/app.js", "/css/style.css"};
        for (String path : paths) {
            MvcResult res = mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andReturn();
            String body = res.getResponse().getContentAsString();
            assertFalse(body.contains("fc-5892ddf4e7434a29a5b453e3a7b40eb9"), "Static asset must not expose Firecrawl key");
            assertFalse(body.contains("expw capo mhhs fsbk"), "Static asset must not expose App Password");
            assertFalse(body.contains("DemoPass123!"), "Static asset must not expose demo password");
        }

        // Register, update profile credentials, and confirm subsequent search & email use the updated credentials
        AuthTokens user = signupAndGetTokens(
                "erin@example.com", "ErinPass1", "fc-erin-initial-key", "erin-old@gmail.com", "old app pass 1111");

        mockMvc.perform(put("/api/profile/firecrawl-key")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("firecrawlApiKey", "fc-erin-updated-key"))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/profile/email-settings")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "sendingEmail", "erin-new@gmail.com",
                                "gmailAppPassword", "new app pass 2222"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sendingEmail").value("erin-new@gmail.com"));

        // Create campaign & send test email using updated SMTP credentials
        String campaignJson = objectMapper.writeValueAsString(Map.of(
                "campaignName", "Erin Campaign",
                "emailSubject", "Hi {{buyerName}}",
                "emailBody", "Offer",
                "senderName", "Erin",
                "senderCompany", "Erin Co",
                "senderEmail", "erin-new@gmail.com",
                "sendingLimit", 5,
                "delayBetweenEmails", 0));

        MvcResult campRes = mockMvc.perform(multipart("/api/campaigns")
                        .file(new org.springframework.mock.web.MockMultipartFile(
                                "campaign", "", MediaType.APPLICATION_JSON_VALUE, campaignJson.getBytes(StandardCharsets.UTF_8)))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user.accessToken))
                .andExpect(status().isCreated())
                .andReturn();
        long campaignId = objectMapper.readTree(campRes.getResponse().getContentAsString()).path("data").path("id").asLong();

        JavaMailSender mockMailSender = mock(JavaMailSender.class);
        when(mockMailSender.createMimeMessage()).thenAnswer(inv -> new MimeMessage((Session) null));
        when(userMailSenderFactory.createGmailSender("erin-new@gmail.com", "new app pass 2222"))
                .thenReturn(mockMailSender);

        mockMvc.perform(post("/api/email/test")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + user.accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "campaignId", campaignId,
                                "recipientEmail", "buyer@example.com",
                                "buyerName", "Buyer",
                                "companyName", "Buyer Co"))))
                .andExpect(status().isOk());

        verify(userMailSenderFactory).createGmailSender("erin-new@gmail.com", "new app pass 2222");
        verify(userMailSenderFactory, never()).createGmailSender("erin-old@gmail.com", "old app pass 1111");

        // Verify updated Firecrawl key is sent on buyer search
        List<String> capturedAuthHeaders = Collections.synchronizedList(new ArrayList<>());
        Field wcField = FirecrawlBuyerSearchService.class.getDeclaredField("webClient");
        wcField.setAccessible(true);
        Object originalWc = wcField.get(firecrawlBuyerSearchService);
        Field edWcField = EmailDiscoveryService.class.getDeclaredField("webClient");
        edWcField.setAccessible(true);
        Object originalEdWc = edWcField.get(emailDiscoveryService);
        try {
            String fakeHtml = "<html><head><title>Acme Bowls Store</title></head><body>"
                    + "<h1>Acme Bowls Store</h1><p>We sell singing bowls in Austin, Texas, USA.</p>"
                    + "<a href=\"mailto:info@erin-buyer.example\">info@erin-buyer.example</a></body></html>";
            edWcField.set(emailDiscoveryService, WebClient.builder().exchangeFunction(req -> Mono.just(
                    ClientResponse.create(HttpStatus.OK).header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_HTML_VALUE).body(fakeHtml).build())).build());

            String firecrawlBody = "{\"success\":true,\"data\":{\"web\":[{\"url\":\"https://erin-buyer.example/singing-bowls\","
                    + "\"title\":\"Singing Bowls | Acme Bowls Store\",\"description\":\"Singing bowls store\"}]}}";
            wcField.set(firecrawlBuyerSearchService, WebClient.builder().exchangeFunction(req -> {
                capturedAuthHeaders.add(req.headers().getFirst(HttpHeaders.AUTHORIZATION));
                return Mono.just(ClientResponse.create(HttpStatus.OK).header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE).body(firecrawlBody).build());
            }).build());

            mockMvc.perform(post("/api/buyers/search-usa")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + user.accessToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "productName", "Singing Bowls",
                                    "resultLimit", 1,
                                    "country", "USA"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalSaved").value(1));

            assertFalse(capturedAuthHeaders.isEmpty());
            assertTrue(capturedAuthHeaders.stream().allMatch("Bearer fc-erin-updated-key"::equals));
        } finally {
            wcField.set(firecrawlBuyerSearchService, originalWc);
            edWcField.set(emailDiscoveryService, originalEdWc);
        }
    }

    private AuthTokens signupAndGetTokens(String loginEmail, String password,
                                          String firecrawlKey, String sendingEmail,
                                          String gmailAppPassword) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                signupPayload(loginEmail, password, password, firecrawlKey, sendingEmail, gmailAppPassword))))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
        return new AuthTokens(data.path("accessToken").asText(), data.path("refreshToken").asText());
    }

    private AuthTokens loginAndGetTokens(String loginEmail, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "loginEmail", loginEmail,
                                "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(res.getResponse().getContentAsString()).path("data");
        return new AuthTokens(data.path("accessToken").asText(), data.path("refreshToken").asText());
    }

    private Map<String, Object> signupPayload(String loginEmail, String password, String confirmPassword,
                                              String firecrawlKey, String sendingEmail, String gmailAppPassword) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("loginEmail", loginEmail);
        map.put("password", password);
        map.put("confirmPassword", confirmPassword);
        map.put("firecrawlApiKey", firecrawlKey);
        map.put("sendingEmail", sendingEmail);
        map.put("gmailAppPassword", gmailAppPassword);
        return map;
    }

    private record AuthTokens(String accessToken, String refreshToken) {}
}
