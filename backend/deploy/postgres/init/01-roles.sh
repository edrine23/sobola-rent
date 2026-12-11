#!/usr/bin/env bash
# Creates the two application roles. The official postgres image runs every script in
# /docker-entrypoint-initdb.d exactly once, when the data volume is first initialised (an empty
# volume). Changing this file later does NOT change an existing database.
#
#   sobola_migrator  owns the schema and every table. Used only by Flyway (DDL).
#   sobola_app       what the running application uses for every request: read and write rows,
#                    nothing else. It cannot create, alter or drop anything, and since it owns
#                    nothing it cannot disable the audit log's append-only trigger either.
#
# The superuser (POSTGRES_USER) is only for administration and backups; the app never uses it.
#
# Used by: docker-compose.yml (dev), deploy/compose.prod.yml (prod), AbstractIntegrationTest.
set -euo pipefail

: "${DB_MIGRATOR_PASSWORD:?DB_MIGRATOR_PASSWORD must be set}"
: "${DB_APP_PASSWORD:?DB_APP_PASSWORD must be set}"
MIGRATOR="${DB_MIGRATOR_USERNAME:-sobola_migrator}"
APP="${DB_APP_USERNAME:-sobola_app}"
SCHEMA="sobola_rent"

psql -v ON_ERROR_STOP=1 \
     --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
     -v db="$POSTGRES_DB" -v schema="$SCHEMA" \
     -v migrator="$MIGRATOR" -v migrator_pw="$DB_MIGRATOR_PASSWORD" \
     -v app="$APP" -v app_pw="$DB_APP_PASSWORD" <<'SQL'
CREATE ROLE :"migrator" LOGIN PASSWORD :'migrator_pw';
CREATE ROLE :"app"      LOGIN PASSWORD :'app_pw' CONNECTION LIMIT 50;

-- Only our roles may connect to this database.
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE :"db" TO :"migrator", :"app";

-- The application schema belongs to the migrator. The app may only look inside it.
CREATE SCHEMA :"schema" AUTHORIZATION :"migrator";
GRANT USAGE ON SCHEMA :"schema" TO :"app";

-- "Default privileges": every table/sequence the migrator creates FROM NOW ON is automatically
-- usable by the app, so no migration ever has to remember a GRANT. Tables that must be stricter
-- (audit_log, flyway_schema_history) revoke inside their migration.
ALTER DEFAULT PRIVILEGES FOR ROLE :"migrator" IN SCHEMA :"schema"
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO :"app";
ALTER DEFAULT PRIVILEGES FOR ROLE :"migrator" IN SCHEMA :"schema"
    GRANT USAGE, SELECT ON SEQUENCES TO :"app";

ALTER ROLE :"migrator" SET search_path = :"schema";
ALTER ROLE :"app"      SET search_path = :"schema";
SQL

echo "01-roles.sh: created roles $MIGRATOR (owner) and $APP (read/write rows only)"
