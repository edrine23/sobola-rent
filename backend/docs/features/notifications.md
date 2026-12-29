# Notifications (M4)

Reliable email and SMS. Module `com.sobolarent.notifications`. It depends on `platform` only, so
any module can send messages without a cycle (see
[ADR 0002](../decisions/0002-notifications-called-not-listening.md)).

| Part | Milestone | Status |
|---|---|---|
| Outbox, SMTP and Africa's Talking senders, retries, SMS cap, support view (`V009`) | M4 | done |
| In-app inbox (`/me/notifications`) and per-member preferences | M18 | later |
| SES bounce/complaint handling and SMS delivery reports | M18 | later (needs `provider_message_id`, already stored) |

## How a message travels

```
use case transaction ──► notifications.send(message)        renders the text, seals it, inserts a
                                                             PENDING row (same transaction)
        commit ──► immediate attempt (@Async, after commit)  usually delivered within a second
                   poller every 5 s (FOR UPDATE SKIP LOCKED) retries, crashes, provider outages
                   maintenance every 10 min (ShedLock)       expires what is overdue, deletes old history
```

- **Never lost**: the message is saved with the business change, so it exists if and only if
  that change committed. A rolled-back transaction sends nothing.
- **At least once**: a message is claimed (SENDING, 2-minute lease), sent with no transaction or
  lock held, then marked by an update guarded on the claim. If the server dies mid-send, the lease
  runs out and the message is sent again. A rare duplicate is possible; a loss is not.
- **Many servers**: `SKIP LOCKED` gives each due message to exactly one worker. The poller runs
  on every server; maintenance runs on one (ShedLock).

## Sending from another module

```java
notifications.send(OutboundMessage.sms(phone, "identity.verification_code",
        MessagePriority.CRITICAL, Duration.ofMinutes(15), userId, code));
```

- Call it inside the use case's transaction (`NotificationsApi`, the module's public facade).
  Without a transaction it makes its own.
- `type` is `module.what`. It names the template and is what support and the metrics see.
- The text comes from `messages.properties`, rendered when the message is queued:
  - `notification.<type>.sms`
  - `notification.<type>.email.subject` and `notification.<type>.email.body`

  `{0}`, `{1}` … are the arguments. Pass codes and amounts as formatted strings (a number would
  get a thousands separator). With arguments, write an apostrophe twice (`''`). A missing template
  fails `send` at once with `IllegalArgumentException`.
- English only for now (`Locale.ENGLISH`). Luganda and Swahili come with the member's language
  preference.
- M4 adds no templates of its own. Identity's (codes and security alerts) came with M5 and are
  listed in [identity.md](identity.md).

## Rules

| Rule | Value |
|---|---|
| Priority | CRITICAL (codes, security alerts) is always claimed before NORMAL |
| Expiry | every message has `expires_at` = queued + `ttl` (at most 3 days); it is never sent late |
| Retries | after 30 s, 2 min, 10 min, 30 min, 1 h, 2 h, 4 h; at most 8 attempts (`RetrySchedule`) |
| Too late to retry | if the next try would come at or after the expiry, the message is EXPIRED at once |
| Permanent failures | fail at once: a recipient refused for good (SMTP 5xx), Africa's Talking 403/404/406/409, HTTP 4xx other than 401/429, an answer with no recipient, a payload that no longer decrypts |
| Retried failures | timeouts, unreachable server, SMTP 4xx, bad SMTP credentials, Africa's Talking 401/402/405/5xx, HTTP 401/429 (an operator can fix these) |
| Daily SMS cap | setting `NOTIFICATIONS_SMS_DAILY_CAP` (default 2,000 per Kampala day). NORMAL SMS wait until the next Kampala midnight without using an attempt, or expire if stale by then. CRITICAL ones always go (and count). The first hit each day is logged at ERROR and audited as `notification.sms_cap_reached` |
| Content at rest | recipient, subject and body sealed with AES-256-GCM (`NOTIFICATION_ENCRYPTION_KEY`), bound to the row id, wiped when the message finishes (DB checks enforce both) |
| History | metadata kept 90 days after a message finishes (`app.notifications.retention`), then deleted |

## Providers

| Channel | Prod | Dev | Tests |
|---|---|---|---|
| Email | SMTP to Amazon SES, `email-smtp.af-south-1.amazonaws.com:587`, STARTTLS required | SMTP to Mailpit (`docker compose up -d`, read at http://localhost:8025); `EMAIL_PROVIDER=LOG` to print instead | LOG sender, plus a Mailpit container for the SMTP adapter |
| SMS | Africa's Talking `POST /version1/messaging` | LOG sender (or the AT sandbox, see `.env.example`) | LOG sender, plus a local HTTP stand-in for Africa's Talking |

- The LOG senders refuse to start in the prod profile, and `application-prod.yaml` fixes the
  providers to SMTP and AFRICASTALKING.
- The mail health check is off: an SMTP outage must not take the app out of service, because the
  outbox already holds and retries the messages. Watch the metric
  `sobola.notifications{channel,outcome}` instead (Prometheus: `sobola_notifications_total`).
  Outcomes: `sent`, `retry`, `failed`, `expired`, `postponed`.

## Configuration

| Property | Env | Default |
|---|---|---|
| `app.notifications.encryption-key` | `NOTIFICATION_ENCRYPTION_KEY` | required (dev has a fallback key) |
| `app.notifications.email.provider` | `EMAIL_PROVIDER` | `LOG`; dev `SMTP`; prod `SMTP` (fixed) |
| `app.notifications.email.from` | `EMAIL_FROM` | `Sobola Rent <no-reply@sobolarent.com>` |
| `spring.mail.host` / `port` / `username` / `password` | `SMTP_HOST` / `SMTP_PORT` / `SMTP_USERNAME` / `SMTP_PASSWORD` | dev `localhost:1025` |
| `app.notifications.sms.provider` | `SMS_PROVIDER` | `LOG`; prod `AFRICASTALKING` (fixed) |
| `app.notifications.sms.africas-talking.*` | `AFRICASTALKING_BASE_URL`, `_USERNAME`, `_API_KEY`, `_SENDER_ID` | base URL `https://api.africastalking.com` |
| `app.notifications.batch-size` | | 20 messages per poll |
| `app.notifications.retention` | | `90d` (at least 7 days) |
| `app.notifications.jobs.poll-cron` / `maintenance-cron` | | every 5 s / every 10 min; `-` in tests |

Changing `NOTIFICATION_ENCRYPTION_KEY` makes messages still waiting in the queue unreadable (they
fail); change it when the queue is empty.

## API

| Endpoint | Auth | Returns |
|---|---|---|
| `GET /api/v1/admin/users/{userId}/messages?page=&size=&sort=createdAt[,asc\|desc]` | `notification:read` (SUPER_ADMIN, PLATFORM_ADMIN, SUPPORT_ADMIN) | a `PageResponse`, newest first: id, type, channel, priority, masked recipient, status, attempts, createdAt, nextAttemptAt (unfinished only), expiresAt, finishedAt, lastError. Never the content |

- The staff hierarchy applies: the account must be strictly below your own level, and never your
  own (`TARGET_NOT_BELOW_YOUR_LEVEL`, `CANNOT_ACT_ON_OWN_ACCOUNT`). Levels are read fresh from the
  database through the platform's `AuthenticatedUserLoader`, so notifications needs no identity
  dependency.
- Every look is audited as `notification.log_viewed` (target: the user).
- Errors: 400 `REQUEST_INVALID` (bad page, size or sort), 401 `UNAUTHENTICATED`, 403 `FORBIDDEN`,
  403 hierarchy codes, 404 `USER_NOT_FOUND`.

## Data model (`V009__notifications_outbox.sql`)

- `outbound_message`: one row per message. Status `PENDING → SENDING → SENT | FAILED | EXPIRED`
  (SENDING goes back to PENDING for a retry or a cap hold). Check constraints: a finished row has
  no content and an unfinished one does; a SENDING row has a lease; expiry is after creation. No
  foreign key to `user_account`: notifications knows no identity tables.
- Partial indexes for the poller (unfinished only), today's SMS count and the retention delete;
  an index on `(recipient_user_id, created_at)` for the support view.
- Permission `notification:read` for SUPER_ADMIN, PLATFORM_ADMIN and SUPPORT_ADMIN.

## Code map

| Class | Role |
|---|---|
| `NotificationsApi`, `OutboundMessage`, `MessageChannel`, `MessagePriority` | the public API |
| `application/NotificationsApiImpl` | renders, seals and queues; schedules the after-commit attempt |
| `application/DeliverMessages` | claims and sends; retry, expiry and the SMS cap |
| `application/MaintainOutbox` | expiry and history clean-up |
| `application/ListUserMessages` | the support view, hierarchy and audit |
| `domain/RetrySchedule` | backoff and give-up rules (pure, unit tested) |
| `domain/EmailSender`, `domain/SmsSender` | sender ports |
| `delivery/SmtpEmailSender`, `delivery/AfricasTalkingSmsSender`, `delivery/LogNotificationSender` | the adapters |
| `persistence/OutboxStore` | all outbox SQL (`JdbcClient`) |
| `config/NotificationJobs` | the poller and the maintenance job |

## Before the first deploy (your actions)

1. Buy `sobolarent.com`; verify it in SES (DKIM, SPF, DMARC); ask AWS for SES production access.
2. Africa's Talking: production account, top-up, sender id `SOBOLA` (letterhead letter, 2–5 days).
3. Set `NOTIFICATION_ENCRYPTION_KEY`, `SMTP_*`, `EMAIL_FROM` and `AFRICASTALKING_*` in `.env.prod`
   (already listed in `deploy/.env.prod.example`).

## Concepts used here

- **Transactional outbox**: the business change and "send this" commit together, then a separate
  step delivers. It replaces "send after commit and hope".
- **`FOR UPDATE SKIP LOCKED`**: each worker locks some due rows and skips rows another worker
  holds, so one table works as a queue for many workers without double delivery.
- **Lease**: a claim that expires on its own, so a crashed worker's messages are picked up again.
- **AES-GCM with associated data**: encryption that also detects tampering; binding to the row id
  stops a payload from being copied into another row.
- **SMS pumping**: bots trigger texts to premium numbers they profit from. Per-number limits in
  the calling modules plus the platform-wide daily cap bound the cost of the worst day.
