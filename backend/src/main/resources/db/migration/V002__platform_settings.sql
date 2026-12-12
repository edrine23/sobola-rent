-- V002: runtime settings overrides
--
-- Defaults live in code (SettingDefinition). A row exists ONLY while an admin overrides a value;
-- deleting the row restores the default. The setting key is the primary key: keys are fixed
-- identifiers, not entities. updated_by has no foreign key: the users table comes in M3.
CREATE TABLE setting_override (
    setting_key VARCHAR(100) PRIMARY KEY,
    value       TEXT         NOT NULL,
    updated_by  UUID,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT chk_setting_override_key CHECK (setting_key ~ '^[A-Z][A-Z0-9_]{2,99}$')
);

CREATE TRIGGER setting_override_set_updated_at
    BEFORE UPDATE ON setting_override
    FOR EACH ROW EXECUTE FUNCTION set_updated_at();
