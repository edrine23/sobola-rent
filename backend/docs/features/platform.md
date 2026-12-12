# Platform (M1)

The shared building blocks every module uses. `platform` is an OPEN Spring Modulith module: any
module may use any of its packages, and it never depends on a feature module.

M1 is built in three pull requests. This file grows with each.

| Part | Packages | Status |
|---|---|---|
| A | `error`, `web`, `time`, `support`, migration `V001` | built |
| B | `audit`, `settings`, `validation`, message bundles | to do |
| C | `idempotency`, `ratelimit`, `scheduling`, event publication registry, Postman `M01-platform` | to do |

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

## Database (`V001__platform_bootstrap.sql`)
- The app role cannot read or change Flyway's migration history.
- `set_updated_at()`: a trigger function that keeps `updated_at` current.
- `reject_modification()`: a trigger function that makes a table append-only (UPDATE and DELETE
  are refused). The app role owns nothing, so it cannot drop or disable the trigger.
- No extensions: the migrator role cannot create them, and nothing needs one yet.
