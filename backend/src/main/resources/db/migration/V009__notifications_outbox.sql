-- V009: notifications outbox (M4). See docs/features/notifications.md.
--
-- A message is written in the SAME transaction as the change that causes it, so it exists if and
-- only if that change committed. Delivery happens afterwards: one attempt right after commit, and a
-- poller for whatever is still due (crash, provider outage, retry).
--
-- The recipient address, subject and body are personal data and may hold a live one-time code, so
-- they live only inside `payload`, AES-GCM encrypted by the app and bound to the row id, and are
-- wiped once the message is sent, fails or expires. What stays is metadata: who, which kind, when,
-- and how it went.
CREATE TABLE outbound_message (
    id                  UUID         PRIMARY KEY,
    channel             VARCHAR(10)  NOT NULL,
    priority            VARCHAR(10)  NOT NULL,
    type                VARCHAR(60)  NOT NULL,   -- e.g. identity.verification_code
    recipient_user_id   UUID,                    -- no foreign key: notifications knows no identity tables
    recipient_masked    VARCHAR(80)  NOT NULL,   -- e.g. j***@example.com, +256******123
    payload             BYTEA,                   -- encrypted {to, subject, body}; NULL once finished
    status              VARCHAR(10)  NOT NULL,
    attempts            INTEGER      NOT NULL DEFAULT 0,
    next_attempt_at     TIMESTAMPTZ  NOT NULL,
    lease_until         TIMESTAMPTZ,             -- set while one worker is sending it
    expires_at          TIMESTAMPTZ  NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL,
    finished_at         TIMESTAMPTZ,
    provider_message_id VARCHAR(200),            -- for bounce and delivery reports (M18)
    last_error          VARCHAR(500),
    CONSTRAINT chk_outbound_message_channel  CHECK (channel IN ('EMAIL', 'SMS')),
    CONSTRAINT chk_outbound_message_priority CHECK (priority IN ('CRITICAL', 'NORMAL')),
    CONSTRAINT chk_outbound_message_status   CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'FAILED', 'EXPIRED')),
    CONSTRAINT chk_outbound_message_attempts CHECK (attempts >= 0),
    CONSTRAINT chk_outbound_message_finished CHECK ((status IN ('SENT', 'FAILED', 'EXPIRED')) = (finished_at IS NOT NULL)),
    CONSTRAINT chk_outbound_message_scrubbed CHECK (finished_at IS NULL OR payload IS NULL),
    CONSTRAINT chk_outbound_message_pending  CHECK (finished_at IS NOT NULL OR payload IS NOT NULL),
    CONSTRAINT chk_outbound_message_lease    CHECK ((status = 'SENDING') = (lease_until IS NOT NULL)),
    CONSTRAINT chk_outbound_message_expiry   CHECK (expires_at > created_at)
);

-- What the poller scans: unfinished messages only, so the index stays small however long the history.
CREATE INDEX ix_outbound_message_due ON outbound_message (next_attempt_at) WHERE status IN ('PENDING', 'SENDING');
-- Support looks up one person's recent messages.
CREATE INDEX ix_outbound_message_user ON outbound_message (recipient_user_id, created_at);
-- Today's SMS count, for the platform-wide daily cap.
CREATE INDEX ix_outbound_message_sms_sent ON outbound_message (finished_at) WHERE channel = 'SMS' AND status = 'SENT';
-- The retention job deletes finished rows older than 90 days.
CREATE INDEX ix_outbound_message_finished ON outbound_message (finished_at) WHERE finished_at IS NOT NULL;

-- ----- support sees how messages to a person went (never their content) -----
INSERT INTO permission (code, description) VALUES
    ('notification:read', 'See which messages were sent to an account and how delivery went');

INSERT INTO role_permission (role_code, permission_code) VALUES
    ('SUPER_ADMIN',    'notification:read'),
    ('PLATFORM_ADMIN', 'notification:read'),
    ('SUPPORT_ADMIN',  'notification:read');
