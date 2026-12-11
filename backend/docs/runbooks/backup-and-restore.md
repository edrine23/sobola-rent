# Runbook: backups and restore

## What we have (O10, option A)

| | |
|---|---|
| What | nightly `pg_dump` (custom format) of the whole database |
| When | 02:30 Kampala time, systemd timer (`Persistent=true`: a missed run happens at next boot) |
| Encryption | `age`, to a public key. The private key is **never on the server**. |
| Where | `/var/backups/sobola` (3 days) + S3-compatible bucket `daily/` (14 days) and `weekly/` (8 weeks) |
| RPO / RTO | up to 24 h of data loss / about 30 min to restore |
| Proof | monthly restore drill (`restore-drill.sh`) |

**Gate:** before Billing & Payments go live, add continuous WAL archiving (pgBackRest, point-in-time
recovery, RPO about 1 minute). Losing a day of payment records is not acceptable.

## Concepts

- **RPO** (recovery point objective): how much data you may lose. Nightly dumps: up to a day.
- **RTO** (recovery time objective): how long you may be down while restoring.
- **3-2-1**: 3 copies, on 2 kinds of storage, 1 off-site. Here: the live database, the local dump,
  the bucket (plus optional EBS snapshots).
- **Public-key encryption for backups**: the server can *create* backups but cannot *read* them.
  An attacker who takes the server gets ciphertext only.
- **Dead man's switch**: an alert that fires when an expected ping does *not* arrive. It catches
  the silent failure where the job stopped running weeks ago.
- **A backup you have never restored is not a backup.** Hence the drill.

## One-time setup

1. **laptop:** create the key pair, keep the private key in your password manager AND offline:
   ```bash
   age-keygen -o sobola-backup.key      # prints "Public key: age1..."
   ```
2. **Bucket** (S3 in another region than the server, or R2/B2): private, versioning on, lifecycle
   rules: `daily/` expire after 14 days, `weekly/` after 60 days. The server's credentials may only
   *put* objects (see server-setup, IAM role), so even a compromised server cannot delete backups.
3. **server**, as `deploy`:
   ```bash
   cd /opt/sobola/backup
   cp backup.env.example backup.env && chmod 600 backup.env
   nano backup.env                      # AGE_RECIPIENT=age1..., BACKUP_S3_URI, PING_URL
   sudo mkdir -p /var/backups/sobola && sudo chown deploy:deploy /var/backups/sobola
   ./backup.sh                          # first run by hand: check it uploads
   sudo cp sobola-backup.service sobola-backup.timer /etc/systemd/system/
   sudo systemctl daemon-reload && sudo systemctl enable --now sobola-backup.timer
   systemctl list-timers sobola-backup.timer
   ```
4. Create a check at healthchecks.io (free) with a 1-day period and 2-hour grace, and put its URL
   in `PING_URL`.

## Monthly restore drill

Run it where the private key is (your laptop, with Docker, bash, age and the aws CLI), from a
checkout of this repository:

```bash
cp deploy/backup/backup.env.example deploy/backup/backup.env    # BACKUP_S3_URI + read credentials
deploy/backup/restore-drill.sh ~/secure/sobola-backup.key       # newest backup from the bucket
```

It restores into a throwaway Postgres 18 (never production) and checks migrations, tables, owner
and row counts. Write the date and result in the ops log. `PASSED` is the only acceptable result.

## Real restore (disaster)

1. Stop the app: `c stop app` (see deploy.md for `c`).
2. Get the newest good backup and the private key onto the server temporarily.
3. Restore into the running Postgres:
   ```bash
   age -d -i sobola-backup.key sobola-<stamp>.dump.age \
     | docker compose -f compose.prod.yml --env-file .env.prod --env-file release.env \
         exec -T postgres sh -c 'pg_restore -U "$POSTGRES_USER" -d "$POSTGRES_DB" --clean --if-exists --exit-on-error'
   ```
4. Start the app (`c start app`), check `/healthz`, then **delete the private key from the server**.
