-- V016: legal documents, acceptances and marketing consents (M8). See docs/features/legal.md and
-- docs/decisions/0005-sign-up-terms-port.md.

-- Every version of every document. A draft has no number yet; publishing gives it the next number,
-- the SHA-256 of its exact text and the date it takes effect. One draft per document and locale.
CREATE TABLE legal_document (
    id                    UUID          PRIMARY KEY,
    document_type         VARCHAR(30)   NOT NULL,
    locale                VARCHAR(10)   NOT NULL DEFAULT 'en',   -- Luganda and Swahili come later
    status                VARCHAR(10)   NOT NULL,
    version_no            INTEGER,                               -- 1, 2, 3... given on publish
    title                 VARCHAR(200)  NOT NULL,
    body                  TEXT          NOT NULL,                -- Markdown
    summary_of_changes    VARCHAR(1000),
    material              BOOLEAN       NOT NULL DEFAULT false,  -- everyone must accept it again
    content_sha256        CHAR(64),                              -- of title + blank line + body
    effective_at          TIMESTAMPTZ,
    published_at          TIMESTAMPTZ,
    published_by          UUID          REFERENCES user_account (id),
    placeholder           BOOLEAN       NOT NULL DEFAULT false,  -- dev and test seed only
    notice_cursor         UUID,                                  -- the last member told about it
    notices_completed_at  TIMESTAMPTZ,
    version               BIGINT        NOT NULL DEFAULT 0,
    created_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT chk_legal_document_type CHECK (document_type IN
        ('TERMS_OF_SERVICE', 'PRIVACY_NOTICE', 'LANDLORD_AGREEMENT', 'SUBSCRIPTION_TERMS')),
    CONSTRAINT chk_legal_document_status CHECK (status IN ('DRAFT', 'PUBLISHED')),
    CONSTRAINT chk_legal_document_published CHECK (
        (status = 'PUBLISHED') = (version_no IS NOT NULL)
        AND (version_no IS NULL) = (content_sha256 IS NULL)
        AND (version_no IS NULL) = (effective_at IS NULL)
        AND (version_no IS NULL) = (published_at IS NULL)),
    CONSTRAINT chk_legal_document_first_is_material CHECK (version_no IS DISTINCT FROM 1 OR material),
    CONSTRAINT chk_legal_document_sha CHECK (content_sha256 IS NULL OR content_sha256 ~ '^[0-9a-f]{64}$')
);

CREATE UNIQUE INDEX uq_legal_document_version ON legal_document (document_type, locale, version_no)
    WHERE version_no IS NOT NULL;
CREATE UNIQUE INDEX uq_legal_document_draft ON legal_document (document_type, locale) WHERE status = 'DRAFT';
CREATE INDEX ix_legal_document_notices ON legal_document (published_at)
    WHERE material AND notices_completed_at IS NULL;

CREATE TRIGGER legal_document_set_updated_at
    BEFORE UPDATE ON legal_document
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- What was published is what people agreed to. On a published row only the notice bookkeeping (and
-- the row's own version and updated_at) may change, and it can never be deleted: the database
-- enforces it, whatever the code does. A draft may be edited or discarded freely.
CREATE FUNCTION legal_document_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.status = 'PUBLISHED' THEN
            RAISE EXCEPTION 'a published legal document can never be deleted' USING ERRCODE = 'check_violation';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.status = 'PUBLISHED' AND (
           NEW.status, NEW.document_type, NEW.locale, NEW.version_no, NEW.title, NEW.body,
           NEW.summary_of_changes, NEW.material, NEW.content_sha256, NEW.effective_at,
           NEW.published_at, NEW.published_by, NEW.placeholder)
       IS DISTINCT FROM (
           OLD.status, OLD.document_type, OLD.locale, OLD.version_no, OLD.title, OLD.body,
           OLD.summary_of_changes, OLD.material, OLD.content_sha256, OLD.effective_at,
           OLD.published_at, OLD.published_by, OLD.placeholder) THEN
        RAISE EXCEPTION 'a published legal document cannot be changed; publish a new version'
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER legal_document_immutable
    BEFORE UPDATE OR DELETE ON legal_document
    FOR EACH ROW EXECUTE FUNCTION legal_document_immutable();

-- Who accepted which exact text, when and from where. Append-only.
CREATE TABLE legal_acceptance (
    id               UUID         PRIMARY KEY,
    user_id          UUID         NOT NULL REFERENCES user_account (id),
    document_id      UUID         NOT NULL REFERENCES legal_document (id),
    document_type    VARCHAR(30)  NOT NULL,
    version_no       INTEGER      NOT NULL,
    content_sha256   CHAR(64)     NOT NULL,
    accepted_at      TIMESTAMPTZ  NOT NULL,
    source           VARCHAR(20)  NOT NULL,
    ip_address       VARCHAR(45),
    user_agent       VARCHAR(255),
    client_platform  VARCHAR(20),
    CONSTRAINT chk_legal_acceptance_source CHECK (source IN ('SIGNUP', 'PROMPT', 'APPLICATION'))
);

CREATE UNIQUE INDEX uq_legal_acceptance_once ON legal_acceptance (user_id, document_id);
CREATE INDEX ix_legal_acceptance_user ON legal_acceptance (user_id, document_type, version_no);

-- Marketing consents: the latest row per type is the current choice; no row means never given.
-- Append-only, so the history reads as a list of decisions.
CREATE TABLE consent_record (
    id               UUID         PRIMARY KEY,
    user_id          UUID         NOT NULL REFERENCES user_account (id),
    consent_type     VARCHAR(30)  NOT NULL,
    granted          BOOLEAN      NOT NULL,
    recorded_at      TIMESTAMPTZ  NOT NULL,
    source           VARCHAR(20)  NOT NULL,
    ip_address       VARCHAR(45),
    user_agent       VARCHAR(255),
    client_platform  VARCHAR(20),
    CONSTRAINT chk_consent_record_type CHECK (consent_type IN ('MARKETING_EMAIL', 'MARKETING_SMS')),
    CONSTRAINT chk_consent_record_source CHECK (source IN ('SETTINGS'))
);

CREATE INDEX ix_consent_record_user ON consent_record (user_id, consent_type, recorded_at DESC);

-- Evidence is only ever added to: the trigger refuses UPDATE, DELETE and TRUNCATE, and the app role
-- is not even allowed to try.
CREATE TRIGGER legal_acceptance_append_only
    BEFORE UPDATE OR DELETE ON legal_acceptance
    FOR EACH ROW EXECUTE FUNCTION reject_modification();
CREATE TRIGGER legal_acceptance_no_truncate
    BEFORE TRUNCATE ON legal_acceptance
    FOR EACH STATEMENT EXECUTE FUNCTION reject_modification();
CREATE TRIGGER consent_record_append_only
    BEFORE UPDATE OR DELETE ON consent_record
    FOR EACH ROW EXECUTE FUNCTION reject_modification();
CREATE TRIGGER consent_record_no_truncate
    BEFORE TRUNCATE ON consent_record
    FOR EACH STATEMENT EXECUTE FUNCTION reject_modification();

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_role}') THEN
        EXECUTE format('REVOKE UPDATE, DELETE, TRUNCATE ON legal_acceptance, consent_record FROM %I', '${app_role}');
    END IF;
END
$$;

-- Who drafts and publishes.
INSERT INTO permission (code, description) VALUES
    ('legal:manage', 'Draft and publish the terms, privacy notice, landlord agreement and subscription terms');

INSERT INTO role_permission (role_code, permission_code) VALUES
    ('SUPER_ADMIN',    'legal:manage'),
    ('PLATFORM_ADMIN', 'legal:manage');
