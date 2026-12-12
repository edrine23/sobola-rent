-- V007: identity accounts (M3): user accounts, credentials, roles and permissions, refresh tokens.
--
-- Accounts are never deleted: they end as status DEACTIVATED, because leases, payments and the
-- audit log keep pointing at them. See docs/features/identity.md.

-- ----- user_account: who someone is -----
CREATE TABLE user_account (
    id                UUID         PRIMARY KEY,
    -- Public id, e.g. SBL-7K3M-9QX2: 7 random Crockford base32 characters + a check character.
    sobola_id         VARCHAR(13)  NOT NULL,
    first_name        VARCHAR(50)  NOT NULL,
    last_name         VARCHAR(50)  NOT NULL,
    email             VARCHAR(254) NOT NULL,
    -- Members always have one; staff may not (M5), and a recycled number can be released.
    phone             VARCHAR(13),
    status            VARCHAR(20)  NOT NULL,
    email_verified_at TIMESTAMPTZ,
    phone_verified_at TIMESTAMPTZ,
    version           BIGINT       NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_user_account_status CHECK (status IN ('INVITED', 'ACTIVE', 'SUSPENDED', 'DEACTIVATED')),
    CONSTRAINT chk_user_account_sobola_id CHECK (sobola_id ~ '^SBL-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$'),
    -- Stored in one spelling only, so uniqueness is real: lower-case email, +256 phone.
    CONSTRAINT chk_user_account_email CHECK (email = lower(btrim(email)) AND position('@' IN email) > 1),
    CONSTRAINT chk_user_account_phone CHECK (phone ~ '^\+256[0-9]{9}$'),
    CONSTRAINT chk_user_account_phone_verified CHECK (phone IS NOT NULL OR phone_verified_at IS NULL)
);
CREATE UNIQUE INDEX uq_user_account_sobola_id ON user_account (sobola_id);
CREATE UNIQUE INDEX uq_user_account_email     ON user_account (email);
CREATE UNIQUE INDEX uq_user_account_phone     ON user_account (phone);  -- NULLs never clash

CREATE TRIGGER user_account_set_updated_at
    BEFORE UPDATE ON user_account
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- ----- credential: how someone proves it, kept apart so the hash is loaded only to check it -----
CREATE TABLE credential (
    user_id              UUID         PRIMARY KEY REFERENCES user_account (id),
    password_hash        VARCHAR(100) NOT NULL,
    password_changed_at  TIMESTAMPTZ  NOT NULL,
    must_change_password BOOLEAN      NOT NULL DEFAULT false,
    -- Access tokens issued before this instant are refused ("log out everywhere", password change).
    tokens_valid_after   TIMESTAMPTZ,
    version              BIGINT       NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TRIGGER credential_set_updated_at
    BEFORE UPDATE ON credential
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- ----- authorization vocabulary: natural keys, the code is the identity -----
CREATE TABLE permission (
    code        VARCHAR(60)  PRIMARY KEY,
    description VARCHAR(255) NOT NULL,
    CONSTRAINT chk_permission_code CHECK (code ~ '^[a-z]+(-[a-z]+)*:[a-z]+(-[a-z]+)*$')
);

-- hierarchy_level: LOWER means MORE power. Staff act only on accounts strictly below their level.
CREATE TABLE role (
    code            VARCHAR(40)  PRIMARY KEY,
    name            VARCHAR(100) NOT NULL,
    description     VARCHAR(255) NOT NULL,
    hierarchy_level INTEGER      NOT NULL,
    staff           BOOLEAN      NOT NULL
);

CREATE TABLE role_permission (
    role_code       VARCHAR(40) NOT NULL REFERENCES role (code),
    permission_code VARCHAR(60) NOT NULL REFERENCES permission (code),
    PRIMARY KEY (role_code, permission_code)
);

CREATE TABLE user_role (
    user_id     UUID        NOT NULL REFERENCES user_account (id),
    role_code   VARCHAR(40) NOT NULL REFERENCES role (code),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, role_code)
);
CREATE INDEX ix_user_role_role ON user_role (role_code);

-- ----- refresh_token: one row per issued token, grouped into sessions ("families") -----
-- A sign-in starts a family; every refresh adds the next token to it. Presenting a token that was
-- already rotated, after the grace period, means it was copied: the whole family is revoked.
CREATE TABLE refresh_token (
    id                 UUID        PRIMARY KEY,
    user_id            UUID        NOT NULL REFERENCES user_account (id),
    family_id          UUID        NOT NULL,
    token_hash         CHAR(64)    NOT NULL,   -- SHA-256 hex; the raw token is never stored
    -- When the family (the session) began: no token of it outlives session start + the maximum.
    session_started_at TIMESTAMPTZ NOT NULL,
    issued_at          TIMESTAMPTZ NOT NULL,
    expires_at         TIMESTAMPTZ NOT NULL,
    rotated_at         TIMESTAMPTZ,            -- exchanged for its successor
    revoked_at         TIMESTAMPTZ,
    revoked_reason     VARCHAR(30),
    client_platform    VARCHAR(20),
    user_agent         VARCHAR(255),
    ip_address         VARCHAR(45),
    CONSTRAINT chk_refresh_token_reason CHECK (revoked_reason IS NULL OR revoked_reason IN
        ('LOGOUT', 'LOGOUT_ALL', 'REUSE_DETECTED', 'SESSION_LIMIT', 'ADMIN', 'PASSWORD_CHANGED')),
    CONSTRAINT chk_refresh_token_revocation CHECK ((revoked_at IS NULL) = (revoked_reason IS NULL)),
    CONSTRAINT chk_refresh_token_times CHECK (session_started_at <= issued_at AND issued_at < expires_at)
);
CREATE UNIQUE INDEX uq_refresh_token_hash ON refresh_token (token_hash);
CREATE INDEX ix_refresh_token_family      ON refresh_token (family_id);
-- Live tokens per user (sessions list, session cap, log out everywhere): small partial index.
CREATE INDEX ix_refresh_token_user_live   ON refresh_token (user_id, issued_at)
    WHERE revoked_at IS NULL AND rotated_at IS NULL;

-- ----- seed: permissions (must equal Permissions.java; IdentitySeedIntegrationTest checks) -----
INSERT INTO permission (code, description) VALUES
    ('settings:read',   'View runtime settings'),
    ('settings:manage', 'Change or reset runtime settings'),
    ('audit:read',      'Read the audit log');

-- ----- seed: roles -----
INSERT INTO role (code, name, description, hierarchy_level, staff) VALUES
    ('SUPER_ADMIN',          'Super administrator',    'Full platform access; at most two live holders', 0,   true),
    ('PLATFORM_ADMIN',       'Platform administrator', 'Manages staff and platform operations',          10,  true),
    ('SUPPORT_ADMIN',        'Support administrator',  'Supports members and handles their accounts',   20,  true),
    ('FINANCE_ADMIN',        'Finance administrator',  'Oversees payments and financial reports',        20,  true),
    ('VERIFICATION_OFFICER', 'Verification officer',   'Reviews identity and landlord verification',     20,  true),
    ('CASE_OFFICER',         'Case officer',           'Investigates reports and cases',                 30,  true),
    ('LANDLORD',             'Landlord',               'Approved landlord with an active subscription',  90,  false),
    ('MEMBER',               'Member',                 'Everyone who signs up',                          100, false);

-- ----- seed: what each role may do (each milestone adds its own rows) -----
INSERT INTO role_permission (role_code, permission_code)
SELECT 'SUPER_ADMIN', code FROM permission;

INSERT INTO role_permission (role_code, permission_code) VALUES
    ('PLATFORM_ADMIN',       'settings:read'),
    ('PLATFORM_ADMIN',       'settings:manage'),
    ('PLATFORM_ADMIN',       'audit:read'),
    ('SUPPORT_ADMIN',        'audit:read'),
    ('FINANCE_ADMIN',        'audit:read'),
    ('VERIFICATION_OFFICER', 'audit:read'),
    ('CASE_OFFICER',         'audit:read');

-- ----- least privilege: the vocabulary changes through migrations only, never at runtime -----
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_role}') THEN
        EXECUTE format('REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON permission, role, role_permission FROM %I',
                       '${app_role}');
    END IF;
END
$$;
