-- V015: identity verification (M7). A member submits their national ID; staff review it. See
-- docs/features/verification.md and docs/decisions/0004-manual-review-with-a-check-seam.md.

-- One row per submission; a member may have several over time (rejected, then submitted again).
-- The NIN and the card number are never stored in clear: *_encrypted is AES-GCM bound to the member,
-- nin_hash is an HMAC "blind index" for uniqueness and duplicate checks, *_masked is what lists show.
CREATE TABLE identity_verification (
    id                    UUID         PRIMARY KEY,
    user_id               UUID         NOT NULL REFERENCES user_account (id),
    document_type         VARCHAR(20)  NOT NULL,
    nin_encrypted         BYTEA        NOT NULL,
    nin_hash              CHAR(64)     NOT NULL,
    nin_masked            VARCHAR(20)  NOT NULL,
    card_number_encrypted BYTEA        NOT NULL,
    card_number_masked    VARCHAR(12)  NOT NULL,
    surname               VARCHAR(50)  NOT NULL,   -- as printed on the card
    given_names           VARCHAR(50)  NOT NULL,
    date_of_birth         DATE         NOT NULL,
    front_file_id         UUID         NOT NULL REFERENCES stored_file (id),
    back_file_id          UUID         NOT NULL REFERENCES stored_file (id),
    selfie_file_id        UUID         NOT NULL REFERENCES stored_file (id),
    status                VARCHAR(15)  NOT NULL,
    -- What an automated check said; it helps the officer and never decides. NOT_CHECKED when no
    -- checker is configured; PENDING while the background job still has to ask.
    data_match            VARCHAR(15)  NOT NULL,   -- the typed details against the authority's record
    face_match            VARCHAR(15)  NOT NULL,   -- the selfie against the authority's photo
    check_provider        VARCHAR(30),
    check_reference       VARCHAR(100),            -- the provider's id for the request
    check_detail          VARCHAR(300),            -- the provider's short explanation, for the officer
    check_attempts        INTEGER      NOT NULL DEFAULT 0,
    checked_at            TIMESTAMPTZ,
    duplicate_of_user_id  UUID         REFERENCES user_account (id),  -- this NIN was already verified there
    submitted_at          TIMESTAMPTZ  NOT NULL,
    claimed_by            UUID         REFERENCES user_account (id),  -- the officer holding it
    claimed_until         TIMESTAMPTZ,
    decided_by            UUID         REFERENCES user_account (id),
    decided_at            TIMESTAMPTZ,
    rejection_reason      VARCHAR(30),
    decision_note         VARCHAR(500),            -- shown to the member after a rejection
    revoked_by            UUID         REFERENCES user_account (id),
    revoked_at            TIMESTAMPTZ,
    revoke_reason         VARCHAR(500),            -- staff only
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMPTZ  NOT NULL,
    updated_at            TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_idv_document_type CHECK (document_type IN ('NATIONAL_ID')),
    CONSTRAINT chk_idv_status        CHECK (status IN ('SUBMITTED', 'IN_REVIEW', 'VERIFIED', 'REJECTED', 'REVOKED')),
    CONSTRAINT chk_idv_data_match    CHECK (data_match IN ('NOT_CHECKED', 'PENDING', 'MATCH', 'MISMATCH', 'NOT_FOUND', 'ERROR')),
    CONSTRAINT chk_idv_face_match    CHECK (face_match IN ('NOT_CHECKED', 'PENDING', 'MATCH', 'MISMATCH', 'NOT_FOUND', 'ERROR')),
    CONSTRAINT chk_idv_rejection     CHECK (rejection_reason IS NULL OR rejection_reason IN
        ('BLURRY_DOCUMENT', 'NAME_MISMATCH', 'DOB_MISMATCH', 'EXPIRED_DOCUMENT', 'SELFIE_MISMATCH',
         'DUPLICATE', 'SUSPECTED_FRAUD', 'OTHER')),
    CONSTRAINT chk_idv_nin_hash      CHECK (nin_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_idv_files_differ  CHECK (front_file_id <> back_file_id AND front_file_id <> selfie_file_id
                                            AND back_file_id <> selfie_file_id),
    CONSTRAINT chk_idv_claim         CHECK ((claimed_by IS NULL) = (claimed_until IS NULL)),
    CONSTRAINT chk_idv_in_review     CHECK (status <> 'IN_REVIEW' OR claimed_by IS NOT NULL),
    CONSTRAINT chk_idv_decided       CHECK ((status IN ('SUBMITTED', 'IN_REVIEW')) = (decided_at IS NULL)
                                            AND (decided_at IS NULL) = (decided_by IS NULL)),
    CONSTRAINT chk_idv_rejected      CHECK ((status = 'REJECTED') = (rejection_reason IS NOT NULL)),
    CONSTRAINT chk_idv_revoked       CHECK ((status = 'REVOKED') = (revoked_at IS NOT NULL)
                                            AND (revoked_at IS NULL) = (revoked_by IS NULL)),
    CONSTRAINT chk_idv_attempts      CHECK (check_attempts >= 0)
);

-- A NIN belongs to at most one verified person. Two officers approving two accounts with the same
-- NIN at the same moment: the second commit fails here, whatever the application checked.
CREATE UNIQUE INDEX uq_idv_verified_nin  ON identity_verification (nin_hash) WHERE status = 'VERIFIED';
-- One open submission per member, and one verified record per member.
CREATE UNIQUE INDEX uq_idv_open_per_user ON identity_verification (user_id) WHERE status IN ('SUBMITTED', 'IN_REVIEW');
CREATE UNIQUE INDEX uq_idv_verified_user ON identity_verification (user_id) WHERE status = 'VERIFIED';
-- The queue, oldest first; a member's history; every record with a NIN (duplicate checks); the
-- background check job.
CREATE INDEX ix_idv_queue   ON identity_verification (submitted_at) WHERE status IN ('SUBMITTED', 'IN_REVIEW');
CREATE INDEX ix_idv_user    ON identity_verification (user_id, submitted_at);
CREATE INDEX ix_idv_nin     ON identity_verification (nin_hash);
CREATE INDEX ix_idv_pending ON identity_verification (submitted_at) WHERE data_match = 'PENDING' OR face_match = 'PENDING';

CREATE TRIGGER identity_verification_set_updated_at
    BEFORE UPDATE ON identity_verification
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Who reviews, who revokes, who may read a NIN in full. SUPER_ADMIN is listed explicitly, as in
-- V011: V007's "every permission" grant covered only the permissions that existed then.
INSERT INTO permission (code, description) VALUES
    ('verification:review', 'Review identity verifications: claim, approve, reject'),
    ('verification:revoke', 'Revoke an identity verification found to be false'),
    ('nin:read-full',       'Reveal a full National Identification Number and card number (every reveal is audited)');

INSERT INTO role_permission (role_code, permission_code) VALUES
    ('SUPER_ADMIN',          'verification:review'),
    ('SUPER_ADMIN',          'verification:revoke'),
    ('SUPER_ADMIN',          'nin:read-full'),
    ('PLATFORM_ADMIN',       'verification:review'),
    ('PLATFORM_ADMIN',       'verification:revoke'),
    ('VERIFICATION_OFFICER', 'verification:review'),
    ('VERIFICATION_OFFICER', 'nin:read-full');
