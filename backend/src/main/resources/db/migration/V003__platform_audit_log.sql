-- V003: append-only audit log
--
-- One row per staff action or read of sensitive data, written in the same transaction as the
-- change it records. Never updated, never deleted. Never store secrets or full national IDs in
-- details. id has no default on purpose: the app supplies a time-ordered UUIDv7.
CREATE TABLE audit_log (
    id              UUID         PRIMARY KEY,
    occurred_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    actor_type      VARCHAR(10)  NOT NULL,
    actor_id        UUID,
    action          VARCHAR(100) NOT NULL,
    target_type     VARCHAR(50),
    target_id       VARCHAR(100),
    details         JSONB,
    ip_address      VARCHAR(45),
    user_agent      VARCHAR(255),
    client_platform VARCHAR(20),
    app_version     VARCHAR(30),
    trace_id        VARCHAR(64),
    CONSTRAINT chk_audit_log_actor_type CHECK (actor_type IN ('USER', 'SYSTEM')),
    CONSTRAINT chk_audit_log_actor_id   CHECK ((actor_type = 'USER') = (actor_id IS NOT NULL))
);

CREATE INDEX ix_audit_log_occurred_at ON audit_log (occurred_at DESC);
CREATE INDEX ix_audit_log_actor       ON audit_log (actor_id, occurred_at DESC);
CREATE INDEX ix_audit_log_target      ON audit_log (target_type, target_id);
CREATE INDEX ix_audit_log_action      ON audit_log (action, occurred_at DESC);

-- Layer 1: the trigger refuses UPDATE, DELETE and TRUNCATE from anyone short of the owner
-- dropping it. The app owns nothing, so it cannot drop or disable it.
CREATE TRIGGER audit_log_append_only
    BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION reject_modification();

CREATE TRIGGER audit_log_no_truncate
    BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION reject_modification();

-- Layer 2: the app role is not even allowed to try ("permission denied").
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_role}') THEN
        EXECUTE format('REVOKE UPDATE, DELETE, TRUNCATE ON audit_log FROM %I', '${app_role}');
    END IF;
END
$$;
