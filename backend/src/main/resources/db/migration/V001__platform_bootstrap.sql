-- V001: platform bootstrap
--
-- The schema itself is created by deploy/postgres/init/01-roles.sh (owned by sobola_migrator) and
-- chosen for every connection by spring.datasource.hikari.connection-init-sql. Do not CREATE
-- SCHEMA here.
--
-- Roles: migrations run as the schema owner (sobola_migrator). The app connects as ${app_role}.
-- Default privileges (set in 01-roles.sh) let the app read and write the rows of every new table
-- and use every new sequence, so migrations never need a GRANT. A table that must be stricter
-- REVOKEs in its own migration, guarded so it is a no-op where the role does not exist.
--
-- No extensions yet: the migrator cannot create them, and nothing needs one. A milestone that
-- needs one adds it to 01-roles.sh (run as the superuser) and documents why.

-- Flyway's own bookkeeping: the app has no business reading or rewriting migration history.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_role}') THEN
        EXECUTE format('REVOKE ALL ON %I FROM %I', '${flyway:table}', '${app_role}');
    END IF;
END
$$;

-- Keeps updated_at current on every UPDATE, for any table that attaches this trigger:
--   CREATE TRIGGER <table>_set_updated_at BEFORE UPDATE ON <table>
--       FOR EACH ROW EXECUTE FUNCTION set_updated_at();
CREATE FUNCTION set_updated_at()
    RETURNS TRIGGER
    LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at = now();
    RETURN NEW;
END;
$$;

-- Blocks UPDATE and DELETE on append-only tables (audit log, ledgers):
--   CREATE TRIGGER <table>_append_only BEFORE UPDATE OR DELETE ON <table>
--       FOR EACH ROW EXECUTE FUNCTION reject_modification();
-- The app role owns nothing, so it cannot drop or disable the trigger.
CREATE FUNCTION reject_modification()
    RETURNS TRIGGER
    LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'table % is append-only: % is not allowed', TG_TABLE_NAME, TG_OP
        USING ERRCODE = 'insufficient_privilege';
END;
$$;
