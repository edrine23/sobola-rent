-- V004: idempotency keys ("no double charges")
--
-- One row per (user, operation, client key). response_json is NULL while the first request is
-- still running. Rows expire after 24 hours and are removed by PlatformJobs.
-- user_id has no foreign key yet: the users table comes in M3, which adds it.
CREATE TABLE idempotency_key (
    user_id       UUID         NOT NULL,
    scope         VARCHAR(60)  NOT NULL,  -- the operation, e.g. subscription.pay
    idem_key      VARCHAR(100) NOT NULL,
    request_hash  CHAR(64)     NOT NULL,  -- SHA-256 of the request body's JSON
    response_json TEXT,
    created_at    TIMESTAMPTZ  NOT NULL,
    expires_at    TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (user_id, scope, idem_key)
);

CREATE INDEX ix_idempotency_key_expires_at ON idempotency_key (expires_at);
