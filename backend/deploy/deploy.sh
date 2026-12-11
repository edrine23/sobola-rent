#!/usr/bin/env bash
# Deploys one image tag ON THE SERVER, with automatic rollback (O9, option A).
#
#   ssh deploy@<server> /opt/sobola/deploy.sh <tag>      deploy a version (tag = git commit sha)
#   ssh deploy@<server> /opt/sobola/deploy.sh --rollback  go back to the previous version
#
# Images are tagged with the commit they were built from and never with "latest", so "what is
# running?" always has an exact answer (cat release.env) and a rollback is just an older tag.
#
# What it does:
#   1. pull the image (the server never builds anything)
#   2. remember the current tag in release.env.previous, write the new one to release.env
#   3. recreate the app container (Flyway migrates on startup; ~10 s of downtime on one server)
#   4. wait for the Docker health check; if it does not turn healthy, roll back automatically
#
# CAUTION, migrations: a rollback runs the OLD code against the NEW schema. Keep migrations
# backward compatible ("expand, then contract": add a column in one release, stop using the old
# one in the next, drop it in a third). Never drop or rename in the same release that stops
# using something.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-180}"
PULL="${PULL:-1}"   # PULL=0 deploys an image that is already present (local testing)

compose() {
    docker compose -f compose.prod.yml --env-file .env.prod --env-file release.env "$@"
}
log() { echo "$(date -u +%FT%TZ) deploy: $*"; }

current_tag() { [ -f release.env ] && sed -n 's/^APP_TAG=//p' release.env || true; }

wait_healthy() {
    local container deadline status
    container="$(compose ps -q app)"
    deadline=$((SECONDS + HEALTH_TIMEOUT))
    while [ $SECONDS -lt $deadline ]; do
        status="$(docker inspect -f '{{.State.Health.Status}}' "$container" 2>/dev/null || echo missing)"
        case "$status" in
            healthy) return 0 ;;
            unhealthy) return 1 ;;
        esac
        sleep 3
    done
    return 1
}

# Returns non-zero instead of exiting, so a failed switch always reaches the rollback below.
switch_to() {
    local tag="$1"
    echo "APP_TAG=$tag" > release.env
    compose up -d --no-deps app || return 1
    # --no-deps: caddy "depends on a healthy app"; without it compose itself would fail (and,
    # with set -e, abort this script) while the new app is still starting or is broken.
    compose up -d --no-deps caddy || return 1
}

if [ "${1:-}" = "--rollback" ]; then
    [ -f release.env.previous ] || { log "no previous release recorded"; exit 1; }
    TAG="$(sed -n 's/^APP_TAG=//p' release.env.previous)"
    log "rolling back to $TAG"
else
    TAG="${1:?usage: deploy.sh <image-tag> | --rollback}"
fi

if ! [[ "$TAG" =~ ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$ ]]; then
    log "refusing invalid tag: $TAG"; exit 1
fi

PREVIOUS="$(current_tag)"
if [ "$TAG" = "$PREVIOUS" ] && [ "${1:-}" != "--rollback" ]; then
    log "$TAG is already running"; exit 0
fi

if [ "$PULL" = "1" ]; then
    log "pulling ghcr.io/edrine23/sobola-rent/backend:$TAG"
    APP_TAG="$TAG" docker compose -f compose.prod.yml --env-file .env.prod pull app
fi

[ -n "$PREVIOUS" ] && echo "APP_TAG=$PREVIOUS" > release.env.previous
log "starting $TAG (previous: ${PREVIOUS:-none})"
if switch_to "$TAG" && wait_healthy; then
    log "$TAG is healthy"
    docker image prune -f --filter "until=168h" > /dev/null   # drop images unused for a week
    exit 0
fi

log "ERROR: $TAG did not become healthy within ${HEALTH_TIMEOUT}s"
compose logs --tail 80 app || true
if [ -n "$PREVIOUS" ] && [ "$PREVIOUS" != "$TAG" ]; then
    log "automatic rollback to $PREVIOUS"
    if switch_to "$PREVIOUS" && wait_healthy; then
        log "rolled back to $PREVIOUS; investigate $TAG before retrying"
    else
        log "CRITICAL: rollback to $PREVIOUS is not healthy either"
    fi
fi
exit 1
