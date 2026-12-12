-- V008: identity protection (M3 B): sign-in throttling per typed identifier, and the payment-retry
-- records (V004) now point at real accounts.

-- ----- login_throttle: failed sign-ins, keyed by WHAT was typed, not by account -----
-- Keying by the (hashed) identifier instead of the account means unknown emails are throttled
-- exactly like real ones: "too many attempts" reveals nothing about which accounts exist. The
-- identifier is stored only as a SHA-256 hash. Re-authentication (password change) uses its own
-- key per account.
CREATE TABLE login_throttle (
    identifier_hash CHAR(64)    PRIMARY KEY,
    failed_attempts INTEGER     NOT NULL DEFAULT 0,
    window_started  TIMESTAMPTZ NOT NULL,
    lock_count      INTEGER     NOT NULL DEFAULT 0,   -- consecutive lockouts: each one doubles
    locked_until    TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_login_throttle_counts CHECK (failed_attempts >= 0 AND lock_count >= 0)
);

CREATE TRIGGER login_throttle_set_updated_at
    BEFORE UPDATE ON login_throttle
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- ----- idempotency_key.user_id gets the foreign key V004 promised -----
ALTER TABLE idempotency_key
    ADD CONSTRAINT fk_idempotency_key_user FOREIGN KEY (user_id) REFERENCES user_account (id);
