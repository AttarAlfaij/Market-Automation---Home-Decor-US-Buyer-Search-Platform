package com.exportautomation.config;

import com.exportautomation.entity.User;
import com.exportautomation.repository.UserRepository;
import com.exportautomation.security.AesGcmEncryptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Safely creates the demo account (alfaijattar786@gmail.com) from DEMO_USER_PASSWORD,
 * encrypts its legacy Firecrawl/SMTP settings from application.properties into the user's
 * own encrypted columns, and associates all pre-existing legacy rows (user_id IS NULL)
 * with that demo account exactly once.
 */
@Component
@ConditionalOnProperty(name = "app.demo.init-enabled", havingValue = "true", matchIfMissing = true)
public class DemoAccountAndLegacyMigrationInitializer implements ApplicationRunner {

    private static final Logger logger = LoggerFactory.getLogger(DemoAccountAndLegacyMigrationInitializer.class);
    private static final String LEGACY_MIGRATION_KEY = "legacy_owner_backfill";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AesGcmEncryptionService encryptionService;
    private final JdbcTemplate jdbcTemplate;

    private final String demoEmail;
    private final String demoPassword;
    private final String legacyFirecrawlKey;
    private final String legacyMailFrom;
    private final String legacySmtpUsername;
    private final String legacySmtpPassword;

    public DemoAccountAndLegacyMigrationInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AesGcmEncryptionService encryptionService,
            JdbcTemplate jdbcTemplate,
            @Value("${app.demo.email:alfaijattar786@gmail.com}") String demoEmail,
            @Value("${app.demo.password:}") String demoPassword,
            @Value("${firecrawl.api.key:}") String legacyFirecrawlKey,
            @Value("${mail.from:}") String legacyMailFrom,
            @Value("${spring.mail.username:}") String legacySmtpUsername,
            @Value("${spring.mail.password:}") String legacySmtpPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.encryptionService = encryptionService;
        this.jdbcTemplate = jdbcTemplate;
        this.demoEmail = demoEmail;
        this.demoPassword = demoPassword;
        this.legacyFirecrawlKey = legacyFirecrawlKey;
        this.legacyMailFrom = legacyMailFrom;
        this.legacySmtpUsername = legacySmtpUsername;
        this.legacySmtpPassword = legacySmtpPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        initializeDemoAccountAndBackfillLegacyData();
    }

    public void initializeDemoAccountAndBackfillLegacyData() {
        String normalizedDemoEmail = demoEmail.trim().toLowerCase();

        User demoUser = userRepository.findByLoginEmailIgnoreCase(normalizedDemoEmail).orElse(null);
        if (demoUser == null) {
            String effectivePassword = resolveDemoPassword();
            if (effectivePassword == null || effectivePassword.isBlank()) {
                logger.warn("DEMO_USER_PASSWORD is not set; skipping demo account initialization for {}. "
                        + "Set DEMO_USER_PASSWORD and APP_ENCRYPTION_KEY to initialize the demo account and associate legacy records.",
                        normalizedDemoEmail);
                return;
            }
            if (!encryptionService.isKeyConfigured()) {
                logger.warn("APP_ENCRYPTION_KEY is not configured; skipping demo account initialization for {}.",
                        normalizedDemoEmail);
                return;
            }

            demoUser = new User();
            demoUser.setLoginEmail(normalizedDemoEmail);
            demoUser.setPasswordHash(passwordEncoder.encode(effectivePassword));
            demoUser.setEnabled(true);
            demoUser.setLegacyOwner(true);

            if (legacyFirecrawlKey != null && !legacyFirecrawlKey.isBlank()) {
                demoUser.setFirecrawlApiKeyEncrypted(encryptionService.encrypt(legacyFirecrawlKey.trim()));
            }

            String effectiveSendingEmail = (legacyMailFrom != null && !legacyMailFrom.isBlank())
                    ? legacyMailFrom.trim().toLowerCase()
                    : (legacySmtpUsername != null && !legacySmtpUsername.isBlank()
                        ? legacySmtpUsername.trim().toLowerCase()
                        : normalizedDemoEmail);
            demoUser.setSendingEmail(effectiveSendingEmail);

            if (legacySmtpPassword != null && !legacySmtpPassword.isBlank()) {
                demoUser.setGmailAppPasswordEncrypted(encryptionService.encrypt(legacySmtpPassword.trim()));
            }

            demoUser = userRepository.save(demoUser);
            logger.info("Initialized demo account '{}' (id={}) with encrypted legacy credentials.",
                    demoUser.getLoginEmail(), demoUser.getId());
        }

        if (hasLegacyBackfillCompleted()) {
            return;
        }

        Long demoUserId = demoUser.getId();
        int buyersUpdated = jdbcTemplate.update("UPDATE buyers SET user_id = ? WHERE user_id IS NULL", demoUserId);
        int campaignsUpdated = jdbcTemplate.update("UPDATE campaigns SET user_id = ? WHERE user_id IS NULL", demoUserId);
        int emailLogsUpdated = jdbcTemplate.update("UPDATE email_logs SET user_id = ? WHERE user_id IS NULL", demoUserId);
        int responsesUpdated = jdbcTemplate.update("UPDATE campaign_responses SET user_id = ? WHERE user_id IS NULL", demoUserId);
        int leadsUpdated = jdbcTemplate.update("UPDATE leads SET user_id = ? WHERE user_id IS NULL", demoUserId);
        int exclusionsUpdated = jdbcTemplate.update("UPDATE campaign_recipient_exclusions SET user_id = ? WHERE user_id IS NULL", demoUserId);

        String notes = String.format(
                "demoUserId=%d buyers=%d campaigns=%d email_logs=%d responses=%d leads=%d exclusions=%d",
                demoUserId, buyersUpdated, campaignsUpdated, emailLogsUpdated,
                responsesUpdated, leadsUpdated, exclusionsUpdated);
        recordLegacyBackfillCompleted(notes);
        logger.info("Completed one-time legacy data association for demo account: {}", notes);
    }

    private String resolveDemoPassword() {
        if (demoPassword != null && !demoPassword.isBlank()) {
            return demoPassword;
        }
        return System.getenv("DEMO_USER_PASSWORD");
    }

    private boolean hasLegacyBackfillCompleted() {
        try {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM app_migration_state WHERE migration_key = ?",
                    Integer.class, LEGACY_MIGRATION_KEY);
            return count != null && count > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void recordLegacyBackfillCompleted(String notes) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO app_migration_state (migration_key, notes) VALUES (?, ?)",
                    LEGACY_MIGRATION_KEY, notes);
        } catch (Exception e) {
            logger.debug("Could not record app_migration_state row (possibly test DB without table): {}", e.getMessage());
        }
    }
}
