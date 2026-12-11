#!/usr/bin/env bash
# Restore drill: proves a backup can actually be restored. A backup that has never been restored
# is a hope, not a backup. Run it monthly, and after any change to the backup setup.
#
#   restore-drill.sh <identity-file> [backup-file]
#
#   identity-file  the age PRIVATE key (never stored on the server; bring it for the drill)
#   backup-file    defaults to the newest local backup; with BACKUP_S3_URI set in backup.env and
#                  no file given, the newest daily backup is downloaded from the bucket.
#
# Restores into a THROWAWAY Postgres container (never touches production), set up with the same
# role script as production, then checks that the data is really there.
set -euo pipefail
umask 077

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
if [ -f "$SCRIPT_DIR/backup.env" ]; then set -a; source "$SCRIPT_DIR/backup.env"; set +a; fi

IDENTITY="${1:?usage: restore-drill.sh <age-identity-file> [backup-file]}"
BACKUP_FILE="${2:-}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/sobola}"
AGE="${AGE_BIN:-age}"
CONTAINER="sobola-restore-drill-$$"
DB="sobola_rent"
WORK="$(mktemp -d)"

log() { echo "$(date -u +%FT%TZ) restore-drill: $*"; }
cleanup() { docker rm -f "$CONTAINER" > /dev/null 2>&1 || true; rm -rf "$WORK"; }
trap cleanup EXIT

if [ -z "$BACKUP_FILE" ] && [ -n "${BACKUP_S3_URI:-}" ]; then
    endpoint=()
    [ -n "${S3_ENDPOINT_URL:-}" ] && endpoint=(--endpoint-url "$S3_ENDPOINT_URL")
    latest="$(aws s3 ls "$BACKUP_S3_URI/daily/" "${endpoint[@]}" | sort | tail -1 | awk '{print $4}')"
    [ -n "$latest" ] || { log "ERROR: no backups found in $BACKUP_S3_URI/daily/"; exit 1; }
    BACKUP_FILE="$WORK/$latest"
    aws s3 cp "$BACKUP_S3_URI/daily/$latest" "$BACKUP_FILE" "${endpoint[@]}" --only-show-errors
fi
if [ -z "$BACKUP_FILE" ]; then
    BACKUP_FILE="$(ls -1t "$BACKUP_DIR"/sobola-*.dump.age 2>/dev/null | head -1 || true)"
fi
[ -f "$BACKUP_FILE" ] || { log "ERROR: no backup file found"; exit 1; }
log "drilling with $BACKUP_FILE"

log "starting a throwaway Postgres 18"
docker run -d --name "$CONTAINER" \
    -e POSTGRES_DB="$DB" -e POSTGRES_USER=postgres -e POSTGRES_PASSWORD=drill-only \
    -e DB_MIGRATOR_PASSWORD=drill-only -e DB_APP_PASSWORD=drill-only \
    -v "$ROOT/postgres/init:/docker-entrypoint-initdb.d:ro" \
    postgres:18-alpine > /dev/null

# The image runs init scripts on a TEMPORARY server that listens on the Unix socket only, then
# restarts it. Asking over TCP (-h 127.0.0.1) therefore only succeeds against the final server.
for _ in $(seq 1 60); do
    if docker exec "$CONTAINER" psql -h 127.0.0.1 -U postgres -d "$DB" -tAc \
        "SELECT 1 FROM pg_roles WHERE rolname = 'sobola_app'" 2>/dev/null | grep -q 1; then
        break
    fi
    sleep 1
done

log "decrypting and restoring"
# --clean --if-exists: the role script already created the (empty) schema; the dump recreates it
# exactly as it was, owner and default privileges included.
"$AGE" -d -i "$IDENTITY" < "$BACKUP_FILE" \
    | docker exec -i "$CONTAINER" pg_restore -U postgres -d "$DB" --clean --if-exists --exit-on-error

log "verifying"
q() { docker exec "$CONTAINER" psql -U postgres -d "$DB" -tAc "$1"; }
migrations="$(q "SELECT count(*) FROM sobola_rent.flyway_schema_history WHERE success")"
tables="$(q "SELECT count(*) FROM pg_tables WHERE schemaname = 'sobola_rent'")"
owner="$(q "SELECT string_agg(DISTINCT tableowner, ',') FROM pg_tables WHERE schemaname = 'sobola_rent'")"
audit_rows="$(q "SELECT count(*) FROM sobola_rent.audit_log")"
settings_rows="$(q "SELECT count(*) FROM sobola_rent.setting_override")"

echo "  migrations applied : $migrations"
echo "  tables             : $tables (owner: $owner)"
echo "  audit_log rows     : $audit_rows"
echo "  setting overrides  : $settings_rows"

if [ "$migrations" -lt 1 ] || [ "$tables" -lt 1 ] || [ "$owner" != "sobola_migrator" ]; then
    log "FAILED: the restored database is incomplete"; exit 1
fi
log "PASSED"
