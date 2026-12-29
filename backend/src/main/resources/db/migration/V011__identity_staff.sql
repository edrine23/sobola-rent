-- V011: staff accounts and staff actions on accounts (M5 part B). See docs/features/identity.md.

-- An invitation to set the first password of a staff account. Only the SHA-256 of the token is
-- stored: the token travels once, in the invitation email. At most one open invitation per person;
-- a new one replaces the old.
CREATE TABLE staff_invitation (
    id         UUID        PRIMARY KEY,
    user_id    UUID        NOT NULL REFERENCES user_account (id),
    token_hash CHAR(64)    NOT NULL,
    invited_by UUID        NOT NULL REFERENCES user_account (id),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    ended_at   TIMESTAMPTZ,
    end_reason VARCHAR(20),
    CONSTRAINT chk_staff_invitation_end_reason CHECK (
        end_reason IS NULL OR end_reason IN ('ACCEPTED', 'REPLACED', 'REVOKED')),
    CONSTRAINT chk_staff_invitation_ended CHECK ((ended_at IS NULL) = (end_reason IS NULL)),
    CONSTRAINT chk_staff_invitation_expiry CHECK (expires_at > created_at)
);
CREATE UNIQUE INDEX uq_staff_invitation_token ON staff_invitation (token_hash);
CREATE UNIQUE INDEX uq_staff_invitation_open  ON staff_invitation (user_id) WHERE ended_at IS NULL;

INSERT INTO permission (code, description) VALUES
    ('staff:create',       'Invite staff, with roles below your own level'),
    ('staff:manage-roles', 'Change the roles of staff below your own level'),
    ('staff:deactivate',   'Close the account of staff below your own level'),
    ('user:read',          'View and look up accounts'),
    ('user:suspend',       'Suspend an account below your own level'),
    ('user:reactivate',    'Reactivate a suspended account below your own level'),
    ('user:force-logout',  'End every session of an account below your own level'),
    ('user:release-phone', 'Remove a recycled phone number from an account below your own level');

-- SUPER_ADMIN is listed explicitly: V007's "every permission" grant covered only the permissions
-- that existed then.
INSERT INTO role_permission (role_code, permission_code)
SELECT role_code, permission_code
FROM (VALUES ('SUPER_ADMIN'), ('PLATFORM_ADMIN')) AS r (role_code)
CROSS JOIN (VALUES ('staff:create'), ('staff:manage-roles'), ('staff:deactivate'), ('user:read'),
                   ('user:suspend'), ('user:reactivate'), ('user:force-logout'), ('user:release-phone'))
    AS p (permission_code);

INSERT INTO role_permission (role_code, permission_code) VALUES
    ('SUPPORT_ADMIN',        'user:read'),
    ('SUPPORT_ADMIN',        'user:suspend'),
    ('SUPPORT_ADMIN',        'user:force-logout'),
    ('SUPPORT_ADMIN',        'user:release-phone'),
    ('FINANCE_ADMIN',        'user:read'),
    ('VERIFICATION_OFFICER', 'user:read'),
    ('CASE_OFFICER',         'user:read');
