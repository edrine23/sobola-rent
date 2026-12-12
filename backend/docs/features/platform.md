# Platform (M1)

The shared building blocks every module uses. `platform` is an OPEN Spring Modulith module: any
module may use any of its packages, and it never depends on a feature module.

M1 is built in three pull requests. This file grows with each.

| Part | Packages | Status |
|---|---|---|
| A | `error`, `web`, `time`, `support`, migration `V001` | built |
| B | `audit`, `settings`, `validation`, message bundles, migrations `V002`, `V003` | built |
| C | `idempotency`, `ratelimit`, `scheduling`, event publication registry, migrations `V004` to `V006`, Postman `M01-platform` | built |

## Errors (`platform.error`)
Every error is an RFC 9457 problem response, `Content-Type: application/problem+json`:

```json
{
  "type": "about:blank",
  "title": "Not Found",
  "status": 404,
  "detail": "No such property",
  "instance": "/api/v1/landlord/properties/0193...",
  "code": "PROPERTY_NOT_FOUND",
  "traceId": "c0a8f1e2-..."
}
```

- **`code`** is stable and machine-readable. Clients branch on it, never on `detail`. Codes are
  never renamed once released.
- **`traceId`** is the request id (see below). Quote it when reporting a problem.
- **`errors`** is added to `VALIDATION_FAILED` responses: a list of `{ field, message }`, sorted
  by field.

Use cases throw a nested type of `ApiException` with a module `ErrorCode`:

| Type | Status |
|---|---|
| `ApiException.BadRequest` | 400 |
| `ApiException.Unauthenticated` | 401 (adds `WWW-Authenticate: Bearer`) |
| `ApiException.Forbidden` | 403 |
| `ApiException.NotFound` | 404 |
| `ApiException.Conflict` | 409 |
| `ApiException.PayloadTooLarge` | 413 |
| `ApiException.UnsupportedMediaType` | 415 |
| `ApiException.BusinessRuleViolation` | 422 |
| `ApiException.RateLimited` | 429 (adds `Retry-After` in whole seconds, rounded up) |
| `ApiException.ServiceUnavailable` | 503 |

Other failures are mapped by `GlobalExceptionHandler`:

| Failure | Status, code |
|---|---|
| Bean validation (`@Valid` body, `@Validated` parameters) | 400 `VALIDATION_FAILED` |
| Unreadable JSON, bad parameter, missing header | 400 `REQUEST_INVALID` |
| Not signed in (from a filter or method security) | 401 `UNAUTHENTICATED` |
| Signed in but not allowed | 403 `FORBIDDEN` |
| Unknown path, wrong method, wrong media type | 404, 405, 415 with the matching code |
| Unique or foreign-key violation (SQLSTATE 23505, 23503) | 409 `DATA_CONFLICT` |
| Optimistic-lock failure | 409 `CONCURRENT_UPDATE` |
| Any other database integrity failure (NOT NULL, CHECK) | 500 `INTERNAL_ERROR`: a bug, logged |
| Anything else | 500 `INTERNAL_ERROR`, logged with the trace id |

Responses never contain SQL, constraint names, stack traces or exception messages from libraries.

Security errors happen in filters, before any controller. `SecurityConfig` hands them to the MVC
exception resolvers, so they get the same format.

## Request id (`platform.web`)
`RequestIdFilter` runs first on every request:

- It accepts the caller's `X-Request-Id` if it is 8 to 64 characters of letters, digits, `.`, `_`
  or `-`. Otherwise it generates a UUID. (Strict, because the value is written to logs.)
- It echoes the id in the `X-Request-Id` response header and puts it in the logging context as
  `traceId`.
- It records `X-Client-Platform` (`WEB`, `ANDROID`, `IOS`, otherwise `UNKNOWN`) and
  `X-App-Version` in the logging context, to see which app versions are still calling.

## API docs: Swagger (`platform.web.ApiDocsConfig`)
- **Where:** http://localhost:8080/swagger-ui.html while the app runs (dev profile). The raw
  description is `/v3/api-docs`. Both are **off in the prod profile**: a public map of the API helps
  attackers more than anyone else.
- **Signing in:** call sign-in in Swagger, copy `accessToken`, click **Authorize** and paste it. The
  token is kept across page reloads.
- **Each endpoint** carries `@Operation` (summary and description) and one `@ApiResponse` per answer,
  naming the error codes; each controller a `@Tag`. Request and response fields get
  `@Schema(example = …)` with Ugandan sample data.
- **Added for every endpoint by `ApiDocsConfig`:** the padlock (dropped for the endpoints in
  `PublicEndpoints`), a 401 answer on protected endpoints, the optional `X-Client-Platform` header,
  and the error body (`Problem`: `status`, `title`, `detail`, `code`, `traceId`, `errors`) on every
  4xx/5xx answer.
- **Enforced:** `ApplicationArchitectureTest.everyEndpointIsDocumented` fails the build for an endpoint
  without `@Operation` and `@ApiResponse`, or a controller without `@Tag`; `ApiDocsIntegrationTest`
  checks the generated description.

## Paging (`platform.web`)
- Query parameters `?page=&size=&sort=`. `page` starts at 0; `size` defaults to 20 and is capped
  at 100; `sort` is `field` or `field,asc|desc`.
- Each endpoint lists the fields it may be sorted by. Any other field is a 400 `REQUEST_INVALID`.
- An `id` tie-breaker is always added, so rows never jump between pages.
- Responses use `PageResponse`: `{ items, page, size, totalElements, totalPages, hasNext }`.

## CORS (`platform.web`)
Browsers may call `/api/**` only from the origins in `CORS_ALLOWED_ORIGINS` (comma-separated,
exact origins; `*` is refused at startup). Empty by default. Only the web app needs this; mobile
apps ignore CORS. Exposed headers: `X-Request-Id`, `Retry-After`, `Location`.

## Time (`platform.time`)
- `BusinessClock` is the only source of the current time. `ApplicationArchitectureTest` fails the
  build on `Instant.now()`, `LocalDate.now()` and similar anywhere else.
- Instants are UTC. Dates are Kampala dates (`app.time.business-zone`, default
  `Africa/Kampala`): `today()`, `toBusinessDate(instant)`, `startOfDay(date)`.
- Tests use `testsupport.MutableClock` to set and move time.

## Support tools (`platform.support`)
| Tool | Use |
|---|---|
| `UuidV7` | Time-ordered ids for rows inserted with plain SQL (JPA entities use Hibernate's `VERSION_7` generator) |
| `TokenGenerator` | 256-bit random tokens for clients (refresh, reset, verification links) |
| `TokenHasher` | SHA-256 hex of a token: the only form stored |
| `AesGcmCipher` | AES-256-GCM for data the app must read back (NIN, message bodies). Tamper-evident; tied to its row through associated data |
| `Masking` | Hides emails, phones, NINs and secrets in logs and audit details |
| `SequenceGenerator` + `SequenceSpec` | References like `PAY-2026-000001`. The year is the Kampala year; numbers are unique and increasing, with possible gaps |
| `AdvisoryLocks` | A named lock held until the transaction ends, for "count, then insert" limits. Must run inside a transaction |

## Audit trail (`platform.audit`)
`AuditTrail.record(actor, action, targetType, targetId, details)` writes one row to `audit_log`
for every staff action and every read of sensitive data (full NIN, ID photos, payments).

- **Same transaction.** It must run inside the caller's transaction (MANDATORY), so the entry
  commits or rolls back with the change it describes. Without a transaction it fails at once.
- **Who and where.** `Actor.user(id)` or `Actor.system()` (jobs). The IP address, user agent,
  client platform, app version and trace id are added automatically.
- **Actions** are lower-case dotted codes owned by the module: `user.suspended`, `setting.changed`.
- **Details** are redacted before they are stored: values under keys that look sensitive
  (`password`, `token`, `secret`, `apiKey`, `nin`, `nationalId`, ...) become `[REDACTED]`, text is
  cut at 500 characters, nesting at 4 levels. A safety net only: mask personal data yourself.
- **Append-only, twice over.** The app role has no UPDATE, DELETE or TRUNCATE permission on
  `audit_log`, and a trigger refuses them for everyone else, including the owner. Kept
  indefinitely for now (decided 2026-12-12).

## Settings (`platform.settings`)
Limits and switches admins can change while the app runs, without a release.

- A module declares each setting as a `SettingDefinition` bean: key (`UPPER_SNAKE_CASE`), type
  (`integer` with a min and max, `bool`, or `text` with a maximum length), default and description.
  Two definitions with the same key stop the app from starting.
- `Settings.get(definition)` returns the admin's override, or the default from code. An
  override that no longer fits the rules (say, the range shrank) is ignored with a warning.
- `Settings.set(...)` and `Settings.reset(...)` change it and write `setting.changed` or
  `setting.reset` to the audit trail with the old and new value. A value outside the rules is a
  400 `REQUEST_INVALID`. The admin endpoints that call these come in a later milestone.
- Only overrides are stored (`setting_override`); deleting the row restores the default.
- Reads are cached for 60 seconds (`SettingOverrideCache`, Caffeine). A change clears this
  server's cache after its transaction commits. With several servers, the others see the change
  within 60 seconds; a shared cache (Redis) can then replace the interface.
- Secrets and deployment values (URLs, keys) are never settings: they are environment variables.

## Input checks (`platform.validation`)
| Annotation | Rule |
|---|---|
| `@ValidUgandaPhone` | A Ugandan mobile: `+2567XXXXXXXX` or `07XXXXXXXX`, spaces and hyphens ignored. Store numbers with `PhoneNumbers.normalizeUganda` (the `+256` form). Fixed lines (`039`, `041`) and foreign numbers are refused |
| `@ValidNin` | 14 letters and digits, the first two letters, case ignored. **Provisional**: not yet checked against NIRA's specification; the rule lives only in `NationalIds` |
| `@StrongPassword` | At least 12 characters, at most 72 bytes, at least 4 different characters, not on `security/common-passwords.txt` (also with digits and symbols removed). Each broken rule is its own message. "Not your own name, email or phone" needs the other fields, so use cases call `PasswordPolicy.violations(password, details)` |
| `@MinimumAge` | Not in the future and at least 18 years ago (configurable per field), on today's Kampala date |

All accept null; add `@NotBlank` or `@NotNull` when the field is required.

## Messages
Text for users lives in `src/main/resources/messages.properties`, never in Java. It is English and
the default for every language; translations will be `messages_lg.properties` (Luganda) and
`messages_sw.properties` (Swahili). Validation messages use it through `{key}` in the annotations.

## No double charges (`platform.idempotency`)
Money endpoints require an `Idempotency-Key` header: a random id from the client (a UUID is ideal),
reused only when retrying the same request. The controller calls
`Idempotency.run(userId, scope, key, request, ResultType.class, () -> ...)` outside any transaction.

| Situation | Result |
|---|---|
| First request with a key | Runs; the answer is kept for 24 hours |
| Retry: same user, operation, key and body | The kept answer again; nothing runs |
| Same key, different body | 422 `IDEMPOTENCY_KEY_REUSED` |
| Same key while the first is still running | 409 `IDEMPOTENCY_REQUEST_IN_PROGRESS` (retry shortly) |
| The first request failed | Nothing kept: a retry runs again |
| No key / malformed key | 400 `IDEMPOTENCY_KEY_REQUIRED` / `IDEMPOTENCY_KEY_INVALID` (8-100 letters, digits, `-`, `_`) |

Keys are per user and per operation (`scope`, such as `subscription.pay`). Expired keys are
deleted hourly by `PlatformJobs`.

## Rate limiting (`platform.ratelimit`)
- A module declares a `RateLimitPolicy` bean: a name, HTTP method, path pattern, a
  `SettingDefinition` for the limit (so admins can tune it) and a period. With no policies, the
  filter does nothing.
- Counted per client IP, before security and before any expensive work. Over the limit: 429
  `RATE_LIMITED` with `Retry-After` (seconds).
- Requests refill gradually (30 a minute is one every 2 seconds), so there is no burst at a
  window's edge.
- Keep per-IP limits generous: mobile networks put many people behind one address.
- Counted in this server's memory (`InMemoryRateLimiter`, Bucket4j). With several servers, a
  client gets the limit once per server; a shared implementation (Bucket4j on Redis) then
  replaces the `RateLimiter` interface.

## Jobs (`platform.scheduling`)
- Jobs are `@Scheduled` methods with `@SchedulerLock`, so each runs on one server at a time (lock
  rows in `shedlock`, timed by the database clock). Crons are properties; the test profile turns
  them off with `-`, and tests call the methods directly.
- `PlatformJobs`:

| Job | When (UTC) | What |
|---|---|---|
| `deleteExpiredIdempotencyKeys` | minute 7 of every hour | Removes idempotency answers past 24 hours |
| `resubmitIncompleteEvents` | every 5 minutes | Retries module events whose listener has not finished after 5 minutes |

## Module events (Spring Modulith registry)
- Events a module publishes are stored in `event_publication`, in the publisher's transaction,
  before listeners run, so none is lost if the server stops.
- A publication is deleted once its listener completes. One whose listener failed stays, and
  `PlatformJobs` retries it. **Listeners must therefore cope with running twice.**

## Database (`V001` to `V006`)
- The app role cannot read or change Flyway's migration history.
- `set_updated_at()`: a trigger function that keeps `updated_at` current.
- `reject_modification()`: a trigger function that makes a table append-only (UPDATE and DELETE
  are refused). The app role owns nothing, so it cannot drop or disable the trigger.
- No extensions: the migrator role cannot create them, and nothing needs one yet.
- `V002`: `setting_override` (key, value, who changed it, timestamps).
- `V003`: `audit_log`, with indexes by time, actor, target and action, and the append-only triggers
  and permissions described above.
- `V004`: `idempotency_key`. `user_id` gets its foreign key in M3, when `users` exists.
- `V005`: `event_publication`, Spring Modulith 2.2's own layout. Compare it on a Modulith upgrade.
- `V006`: `shedlock`.

## Postman
`postman/collections/M01-platform.postman_collection.json`: health, liveness, readiness, the
request id, and the problem format for 401 and 405. No login needed.

The security rules (tokens, permissions, the forced password change, the staff hierarchy) are in [`security.md`](security.md) (M2).
