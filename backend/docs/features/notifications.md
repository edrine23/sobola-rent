# Feature 3: Notifications

Reliable email and SMS. Package `infrastructure/notification` (a technical capability with no
business words, N10). Decisions N1–N13 (4 Nov 2026).

| Slice | Branch | Status |
|---|---|---|
| 3a delivery: outbox, SMTP and Africa's Talking senders, retries, SMS cap, support view (V9) | `feature/notifications-delivery` | **this PR** |
| 3b in-app inbox (`/me/notifications`) and per-member preferences | `feature/notification` | with Landlord application |
| bounce handling (SES) and SMS delivery reports (N13) | | before the first deploy |

## How a message travels (N2)

```
use case transaction ──► notifications.queue(message)        row in outbound_messages, PENDING,
                                                              content encrypted (same transaction)
        commit ──► immediate attempt (async, after commit)    usually delivered in about a second
                   poller every 5 s (FOR UPDATE SKIP LOCKED)  retries, crashes, provider outages
                   maintenance every 10 min (ShedLock)        expires overdue, deletes old history
```

- **Never lost**: the message is saved with the business change, so it exists if and only if
  that change committed. Rolled back = nothing sent.
- **At least once**: a message is claimed (SENDING, 2-minute lease), sent with no transaction or
  lock held, then marked. If the process dies mid-send, the lease runs out and it is sent again,
  so a rare duplicate is possible and a loss is not.
- **Many instances**: `SKIP LOCKED` gives each due message to exactly one worker.

## Sending code: how features use it

```java
notifications.queue(OutboundMessage.sms(phone, text, "tenancy.rent_reminder",
        MessagePriority.NORMAL, Duration.ofHours(24), userId));
```

Call it inside the use case's transaction. `type` is `feature.what`. Templates live in code next
to the feature (like `IdentityMessages`), in English for now (N9).

## Rules

| Rule | Value |
|---|---|
| Priority (N7) | CRITICAL (codes, security alerts) is always claimed before NORMAL |
| Expiry (N6) | every message has `expires_at`: codes 15 min, alerts 24 h, at most 3 days; never sent late |
| Retries (N6) | after 30 s, 2 min, 10 min, 30 min, 1 h, 2 h, 4 h; at most 8 attempts |
| Permanent failures | fail at once: refused recipient (SMTP 5xx), AT 403/404/406/409, HTTP 400 |
| Retried failures | timeouts, SMTP 4xx, bad credentials, AT 401/402/405/5xx (an operator can fix these) |
| Daily SMS cap (N8) | setting `SMS_DAILY_CAP` (default 2,000 per Kampala day): NORMAL SMS wait until tomorrow; CRITICAL always go; the first hit each day is logged at ERROR and audited `notification.sms_cap_reached` |
| Content at rest (N5) | recipient, subject and body AES-256-GCM encrypted (`NOTIFICATION_ENCRYPTION_KEY`), bound to the row id, wiped when the message finishes |
| History | metadata kept 90 days after finishing, then deleted |

## Providers

| Channel | Prod | Dev | Tests |
|---|---|---|---|
| Email (N3) | SMTP to Amazon SES, `email-smtp.af-south-1.amazonaws.com:587` | SMTP to Mailpit, read at http://localhost:8025 | log sender (and a Mailpit container for the SMTP adapter) |
| SMS (N4) | Africa's Talking `POST /version1/messaging` | log sender (or the AT sandbox) | log sender, plus a local HTTP stand-in for AT |

The log senders (`EMAIL_PROVIDER=LOG`, `SMS_PROVIDER=LOG`) refuse to start in the prod profile.
The mail health check is off: an SMTP outage must not take the app out of service, because the
outbox already holds and retries the messages. Watch the metric
`sobola_notifications_total{channel,outcome}` instead (outcomes: sent, retry, failed, expired, postponed).

## API

| Endpoint | Auth | Returns |
|---|---|---|
| `GET /api/v1/admin/users/{id}/messages?limit=50` | `notification:read` (super, platform, support admins) | newest first: type, channel, priority, masked recipient, status, attempts, times, last error; never the content |

## Data model (V9)

- `outbound_messages`: one row per message. Status `PENDING → SENDING → SENT | FAILED | EXPIRED`
  (SENDING can go back to PENDING for a retry). Check constraints make sure a finished row has no
  content and a SENDING row has a lease. No foreign key to `users`: infrastructure knows no
  feature tables.
- `shedlock`: one row per locked job.

## Before the first deploy (your actions)

1. Buy `sobolarent.com`; verify it in SES (DKIM, SPF, DMARC); ask AWS to leave the SES sandbox.
2. Africa's Talking: production account, top-up, sender id `SOBOLA` (letterhead letter, 2–5 days).
3. Set `NOTIFICATION_ENCRYPTION_KEY`, `SMTP_*`, `AFRICASTALKING_*` in `.env.prod`.

## Concepts used here

- **Transactional outbox**: the business change and "send this" commit together, then a separate
  step delivers. It replaces "send after commit and hope".
- **`FOR UPDATE SKIP LOCKED`**: each worker locks some due rows and skips rows another worker
  holds, so a table works as a queue for many workers without double delivery. A mutation test
  removed it once: one message went out 4 times.
- **Lease**: a claim that expires on its own, so a crashed worker's messages are picked up again.
- **ShedLock**: for jobs that must run on one instance at a time; it keeps the lock in a table,
  timed by the database clock.
- **AES-GCM with associated data**: encryption that also detects tampering; binding to the row id
  stops a payload from being copied into another row.
- **SMS pumping**: bots trigger texts to premium numbers they profit from; per-number limits plus
  a platform-wide daily cap bound the cost of the worst day.
