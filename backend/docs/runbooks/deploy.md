# Runbook: deploy and roll back

## Release flow

```
feature/* --PR--> dev --PR--> main --CI--> ghcr.io/edrine23/sobola-rent/backend:<sha> --deploy.sh--> server
```

1. Open a PR `dev → main` titled `Release YYYY-MM-DD`. CI runs tests and the image scan.
2. Merge it. CI runs again on `main` and **publishes** the image tagged with the merge commit's sha.
3. Copy that sha from the green Actions run, then from your laptop:

```bash
ssh deploy@api.sobolarent.com /opt/sobola/deploy.sh <sha>
```

`deploy.sh` pulls the image, records the current version in `release.env.previous`, recreates the
app (Flyway applies new migrations on startup), and waits for the Docker health check. If the new
version is not healthy within 3 minutes, **it rolls back to the previous version by itself** and
exits with an error.

Expect ~10 seconds of 503s while the single app container restarts.

## Roll back by hand

```bash
ssh deploy@api.sobolarent.com /opt/sobola/deploy.sh --rollback   # previous version
ssh deploy@api.sobolarent.com /opt/sobola/deploy.sh <older-sha>  # any published version
```

## Rules that make rollback safe

- **Never `latest`.** Tags are commit shas; `cat /opt/sobola/release.env` says exactly what runs.
- **Migrations must work with the previous code too** ("expand, then contract"). A rollback runs
  old code against the new schema; Flyway never undoes a migration.
  - add a column as nullable (or with a default) → release → start using it → release → later drop
    whatever is no longer used.
  - never rename or drop something in the same release that stops using it.
- A failed migration stops the app from starting, so the automatic rollback kicks in. Fix the
  migration in a NEW version; never edit one that already ran in production.

## Useful commands (on the server, in /opt/sobola)

```bash
c() { docker compose -f compose.prod.yml --env-file .env.prod --env-file release.env "$@"; }
c ps                     # what is running, health
c logs -f --tail 200 app # application logs (JSON)
c restart app
```
