#!/usr/bin/env bash
# Nightly encrypted logical backup of the production database (O10, option A).
#
#   pg_dump (custom format) --> age (encrypt to a PUBLIC key) --> local file --> S3-compatible bucket
#
# Encryption uses only the PUBLIC key, which lives on the server. The PRIVATE key never does: it
# sits in your password manager and offline. So whoever breaks into the server cannot read any
# backup, not even old ones in the bucket.
#
# Run by the systemd timer in this directory (see docs/runbooks/backup-and-restore.md).
# Configuration: backup.env next to this script (copy backup.env.example).
set -euo pipefail
umask 077   # every file this script creates is readable by its owner only

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"          # /opt/sobola on the server
# set -a: export everything from backup.env, so the aws CLI sees the bucket credentials.
set -a
# shellcheck source=/dev/null
source "$SCRIPT_DIR/backup.env"
set +a

: "${AGE_RECIPIENT:?AGE_RECIPIENT (the age public key, age1...) must be set in backup.env}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/sobola}"
KEEP_LOCAL_DAYS="${KEEP_LOCAL_DAYS:-3}"
AGE="${AGE_BIN:-age}"

compose() {
    docker compose -f "$ROOT/compose.prod.yml" --env-file "$ROOT/.env.prod" --env-file "$ROOT/release.env" "$@"
}

log() { echo "$(date -u +%FT%TZ) backup: $*"; }

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
file="$BACKUP_DIR/sobola-$stamp.dump.age"
mkdir -p "$BACKUP_DIR"

log "dumping database"
# pipefail: if pg_dump fails half-way, the whole pipeline fails and the .partial file is removed.
trap 'rm -f "$file.partial"' EXIT
compose exec -T postgres sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" --format=custom' \
    | "$AGE" -r "$AGE_RECIPIENT" > "$file.partial"
mv "$file.partial" "$file"
trap - EXIT

size=$(wc -c < "$file")
if [ "$size" -lt 1024 ]; then
    log "ERROR: backup is only $size bytes, something is wrong"; exit 1
fi
log "wrote $file ($size bytes)"

if [ -n "${BACKUP_S3_URI:-}" ]; then
    endpoint=()
    [ -n "${S3_ENDPOINT_URL:-}" ] && endpoint=(--endpoint-url "$S3_ENDPOINT_URL")
    aws s3 cp "$file" "$BACKUP_S3_URI/daily/" "${endpoint[@]}" --only-show-errors
    # Sunday's backup is also kept as a weekly copy. Retention (14 daily / 8 weekly) is a bucket
    # lifecycle rule, so this script never needs permission to delete anything remotely.
    if [ "$(date -u +%u)" = "7" ]; then
        aws s3 cp "$file" "$BACKUP_S3_URI/weekly/" "${endpoint[@]}" --only-show-errors
    fi
    log "uploaded to $BACKUP_S3_URI"
else
    log "WARNING: BACKUP_S3_URI is empty, the backup exists on this server only (not a real backup yet)"
fi

find "$BACKUP_DIR" -name 'sobola-*.dump.age' -mtime +"$KEEP_LOCAL_DAYS" -delete

# Dead man's switch: an external service expects this ping every day and alerts you when it does
# NOT arrive, which catches the failure mode "the backup job silently stopped running".
if [ -n "${PING_URL:-}" ]; then
    curl -fsS -m 10 --retry 3 "$PING_URL" > /dev/null
fi
log "done"
