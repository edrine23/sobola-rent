-- V010: one-time codes (M5 part A): verifying email and phone, resetting a password, changing
-- contact details. See docs/features/identity.md.

-- One row per code SENT. Rows are kept after use: they are the history the send limits count
-- (cooldown, per hour, SMS per number per day). The code itself is never stored, only an
-- HMAC-SHA256 of it under a server secret: a 6-digit code has a million values, so a plain hash
-- would be reversed instantly by anyone holding a copy of the database.
CREATE TABLE verification_code (
    id         UUID         PRIMARY KEY,
    user_id    UUID         NOT NULL REFERENCES user_account (id),
    purpose    VARCHAR(30)  NOT NULL,
    channel    VARCHAR(10)  NOT NULL,
    target     VARCHAR(254) NOT NULL,   -- the canonical email or +256 phone the code was sent to
    code_hash  CHAR(64)     NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    expires_at TIMESTAMPTZ  NOT NULL,
    attempts   INTEGER      NOT NULL DEFAULT 0,
    ended_at   TIMESTAMPTZ,
    end_reason VARCHAR(20),
    CONSTRAINT chk_verification_code_purpose CHECK (purpose IN
        ('EMAIL_VERIFICATION', 'PHONE_VERIFICATION', 'PASSWORD_RESET', 'EMAIL_CHANGE', 'PHONE_CHANGE')),
    CONSTRAINT chk_verification_code_channel CHECK (channel IN ('EMAIL', 'SMS')),
    -- REVOKED: the number it was sent to was released from the account (M5 part B).
    CONSTRAINT chk_verification_code_end_reason CHECK (
        end_reason IS NULL OR end_reason IN ('USED', 'REPLACED', 'TOO_MANY_ATTEMPTS', 'REVOKED')),
    CONSTRAINT chk_verification_code_ended CHECK ((ended_at IS NULL) = (end_reason IS NULL)),
    CONSTRAINT chk_verification_code_attempts CHECK (attempts >= 0),
    CONSTRAINT chk_verification_code_expiry CHECK (expires_at > created_at)
);
-- At most one live code per account and purpose: issuing a new one ends the previous one first.
CREATE UNIQUE INDEX uq_verification_code_live ON verification_code (user_id, purpose) WHERE ended_at IS NULL;
CREATE INDEX ix_verification_code_user_sent   ON verification_code (user_id, purpose, created_at);
CREATE INDEX ix_verification_code_target_sent ON verification_code (channel, target, created_at);

-- A confirmed contact change ends the other sessions too.
ALTER TABLE refresh_token DROP CONSTRAINT chk_refresh_token_reason;
ALTER TABLE refresh_token ADD CONSTRAINT chk_refresh_token_reason CHECK (revoked_reason IS NULL OR revoked_reason IN
    ('LOGOUT', 'LOGOUT_ALL', 'REUSE_DETECTED', 'SESSION_LIMIT', 'ADMIN', 'PASSWORD_CHANGED', 'CONTACT_CHANGED'));
