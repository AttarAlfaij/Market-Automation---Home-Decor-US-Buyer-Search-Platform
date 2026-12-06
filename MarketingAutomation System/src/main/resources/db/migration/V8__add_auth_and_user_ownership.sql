-- V8: Add authentication tables and non-destructive per-user ownership columns.
-- Idempotent & non-destructive: never deletes, truncates, or overwrites existing records.

CREATE TABLE IF NOT EXISTS users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    login_email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    firecrawl_api_key_encrypted TEXT NULL,
    sending_email VARCHAR(255) NULL,
    gmail_app_password_encrypted TEXT NULL,
    enabled TINYINT(1) NOT NULL DEFAULT 1,
    is_legacy_owner TINYINT(1) NOT NULL DEFAULT 0,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_users_login_email (login_email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    family_id VARCHAR(64) NOT NULL,
    expires_at DATETIME NOT NULL,
    revoked_at DATETIME NULL,
    replaced_by_token_hash VARCHAR(64) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_rt_token_hash (token_hash),
    INDEX idx_rt_user_id (user_id),
    INDEX idx_rt_family_id (family_id),
    CONSTRAINT fk_rt_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at DATETIME NOT NULL,
    used_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_prt_token_hash (token_hash),
    INDEX idx_prt_user_id (user_id),
    CONSTRAINT fk_prt_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS revoked_access_tokens (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    jti VARCHAR(64) NOT NULL,
    user_id BIGINT NOT NULL,
    expires_at DATETIME NOT NULL,
    revoked_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_rat_jti (jti),
    INDEX idx_rat_expires_at (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS app_migration_state (
    migration_key VARCHAR(100) PRIMARY KEY,
    executed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    notes VARCHAR(500) NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DELIMITER //

DROP PROCEDURE IF EXISTS v8_add_column_if_not_exists //
CREATE PROCEDURE v8_add_column_if_not_exists(
    IN tbl VARCHAR(64),
    IN col VARCHAR(64),
    IN definition TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = tbl
          AND COLUMN_NAME = col
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD COLUMN `', col, '` ', definition);
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //

DROP PROCEDURE IF EXISTS v8_add_index_if_not_exists //
CREATE PROCEDURE v8_add_index_if_not_exists(
    IN tbl VARCHAR(64),
    IN idx VARCHAR(64),
    IN cols VARCHAR(255),
    IN is_unique TINYINT(1)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = tbl
          AND INDEX_NAME = idx
    ) THEN
        IF is_unique = 1 THEN
            SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD UNIQUE KEY `', idx, '` (', cols, ')');
        ELSE
            SET @sql = CONCAT('ALTER TABLE `', tbl, '` ADD INDEX `', idx, '` (', cols, ')');
        END IF;
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //

DROP PROCEDURE IF EXISTS v8_drop_index_if_exists //
CREATE PROCEDURE v8_drop_index_if_exists(
    IN tbl VARCHAR(64),
    IN idx VARCHAR(64)
)
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = tbl
          AND INDEX_NAME = idx
    ) THEN
        SET @sql = CONCAT('ALTER TABLE `', tbl, '` DROP INDEX `', idx, '`');
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //

DROP PROCEDURE IF EXISTS v8_add_fk_if_not_exists //
CREATE PROCEDURE v8_add_fk_if_not_exists(
    IN tbl VARCHAR(64),
    IN fk_name VARCHAR(64),
    IN col VARCHAR(64)
)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.TABLE_CONSTRAINTS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = tbl
          AND CONSTRAINT_NAME = fk_name
          AND CONSTRAINT_TYPE = 'FOREIGN KEY'
    ) THEN
        SET @sql = CONCAT(
            'ALTER TABLE `', tbl, '` ADD CONSTRAINT `', fk_name,
            '` FOREIGN KEY (`', col, '`) REFERENCES `users` (`id`)'
        );
        PREPARE stmt FROM @sql;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END //

DELIMITER ;

-- Add user_id ownership columns non-destructively (NULL initially until demo account backfill)
CALL v8_add_column_if_not_exists('buyers', 'user_id', 'BIGINT NULL AFTER id');
CALL v8_add_column_if_not_exists('campaigns', 'user_id', 'BIGINT NULL AFTER id');
CALL v8_add_column_if_not_exists('email_logs', 'user_id', 'BIGINT NULL AFTER id');
CALL v8_add_column_if_not_exists('campaign_responses', 'user_id', 'BIGINT NULL AFTER id');
CALL v8_add_column_if_not_exists('leads', 'user_id', 'BIGINT NULL AFTER id');
CALL v8_add_column_if_not_exists('campaign_recipient_exclusions', 'user_id', 'BIGINT NULL AFTER id');

-- Replace global buyer email uniqueness with per-user email uniqueness
CALL v8_drop_index_if_exists('buyers', 'unique_buyer_email');
CALL v8_add_index_if_not_exists('buyers', 'uk_buyers_user_email', '`user_id`, `email`', 1);

-- Indexes on user_id
CALL v8_add_index_if_not_exists('buyers', 'idx_buyers_user_id', '`user_id`', 0);
CALL v8_add_index_if_not_exists('campaigns', 'idx_campaigns_user_id', '`user_id`', 0);
CALL v8_add_index_if_not_exists('email_logs', 'idx_email_logs_user_id', '`user_id`', 0);
CALL v8_add_index_if_not_exists('campaign_responses', 'idx_cr_user_id', '`user_id`', 0);
CALL v8_add_index_if_not_exists('leads', 'idx_leads_user_id', '`user_id`', 0);
CALL v8_add_index_if_not_exists('campaign_recipient_exclusions', 'idx_cre_user_id', '`user_id`', 0);

-- Foreign keys to users(id)
CALL v8_add_fk_if_not_exists('buyers', 'fk_buyers_user', 'user_id');
CALL v8_add_fk_if_not_exists('campaigns', 'fk_campaigns_user', 'user_id');
CALL v8_add_fk_if_not_exists('email_logs', 'fk_email_logs_user', 'user_id');
CALL v8_add_fk_if_not_exists('campaign_responses', 'fk_campaign_responses_user', 'user_id');
CALL v8_add_fk_if_not_exists('leads', 'fk_leads_user', 'user_id');
CALL v8_add_fk_if_not_exists('campaign_recipient_exclusions', 'fk_cre_user', 'user_id');

DROP PROCEDURE IF EXISTS v8_add_column_if_not_exists;
DROP PROCEDURE IF EXISTS v8_add_index_if_not_exists;
DROP PROCEDURE IF EXISTS v8_drop_index_if_exists;
DROP PROCEDURE IF EXISTS v8_add_fk_if_not_exists;
