-- V012: files (M6). Every upload is checked, cleaned and stored privately; see docs/features/files.md.

-- One row per uploaded file. The bytes live in an object store (S3 in prod, local disk in dev);
-- this row is everything known about them. Storage keys are random: nothing about the person or
-- the file is in the name. Deleted rows stay (deleted_at) as history; their bytes are purged.
CREATE TABLE stored_file (
    id             UUID         PRIMARY KEY,
    owner_user_id  UUID         NOT NULL REFERENCES user_account (id),   -- who uploaded it
    purpose        VARCHAR(30)  NOT NULL,
    status         VARCHAR(15)  NOT NULL,
    content_type   VARCHAR(50)  NOT NULL,   -- of what is stored (images are re-encoded to JPEG)
    stored_bytes   BIGINT       NOT NULL,   -- every variant together: what counts against the quota
    original_name  VARCHAR(255),            -- for display only, never used as a path
    sha256         CHAR(64)     NOT NULL,   -- of the bytes as uploaded (evidence, duplicate checks)
    width          INTEGER,
    height         INTEGER,
    has_thumbnail  BOOLEAN      NOT NULL,
    store          VARCHAR(10)  NOT NULL,   -- where the bytes are; never assumed from configuration
    storage_key    VARCHAR(200) NOT NULL,
    sealed         BOOLEAN      NOT NULL,   -- encrypted by the application before storing
    is_public      BOOLEAN      NOT NULL DEFAULT false,
    attached_type  VARCHAR(40),             -- the record that uses it, e.g. USER_PHOTO
    attached_id    UUID,
    attached_at    TIMESTAMPTZ,
    retain_until   TIMESTAMPTZ,             -- set by the owning module; deleted after it
    scan_attempts  INTEGER      NOT NULL DEFAULT 0,
    scanned_at     TIMESTAMPTZ,
    deleted_at     TIMESTAMPTZ,
    purged_at      TIMESTAMPTZ,             -- the bytes are gone from the store
    version        BIGINT       NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ  NOT NULL,
    updated_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT chk_stored_file_purpose CHECK (purpose IN
        ('KYC_DOCUMENT', 'LANDLORD_DOCUMENT', 'LISTING_PHOTO', 'MAINTENANCE_PHOTO', 'PROFILE_PHOTO')),
    CONSTRAINT chk_stored_file_status  CHECK (status IN ('STORING', 'PENDING_SCAN', 'READY')),
    CONSTRAINT chk_stored_file_store   CHECK (store IN ('LOCAL', 'S3')),
    CONSTRAINT chk_stored_file_size    CHECK (stored_bytes > 0),
    CONSTRAINT chk_stored_file_attached CHECK ((attached_type IS NULL) = (attached_id IS NULL)
                                               AND (attached_id IS NULL) = (attached_at IS NULL)),
    CONSTRAINT chk_stored_file_public  CHECK (NOT is_public
                                              OR (status = 'READY' AND attached_at IS NOT NULL AND deleted_at IS NULL)),
    CONSTRAINT chk_stored_file_purged  CHECK (purged_at IS NULL OR deleted_at IS NOT NULL)
);
CREATE UNIQUE INDEX uq_stored_file_storage_key ON stored_file (storage_key);
-- One person's live files (quota, hourly count).
CREATE INDEX ix_stored_file_owner      ON stored_file (owner_user_id, created_at) WHERE deleted_at IS NULL;
-- What a record uses.
CREATE INDEX ix_stored_file_attached   ON stored_file (attached_type, attached_id) WHERE deleted_at IS NULL;
-- The maintenance job: never attached, waiting for a scan, deleted but bytes still stored.
CREATE INDEX ix_stored_file_unattached ON stored_file (created_at) WHERE attached_at IS NULL AND deleted_at IS NULL;
CREATE INDEX ix_stored_file_pending    ON stored_file (created_at) WHERE status = 'PENDING_SCAN' AND deleted_at IS NULL;
CREATE INDEX ix_stored_file_to_purge   ON stored_file (deleted_at) WHERE deleted_at IS NOT NULL AND purged_at IS NULL;

CREATE TRIGGER stored_file_set_updated_at
    BEFORE UPDATE ON stored_file
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Staff who may open identity and landlord documents; every view is audited.
INSERT INTO permission (code, description) VALUES
    ('file:read-sensitive', 'Open identity and landlord documents (every view is audited)');

INSERT INTO role_permission (role_code, permission_code) VALUES
    ('SUPER_ADMIN',          'file:read-sensitive'),
    ('VERIFICATION_OFFICER', 'file:read-sensitive');
