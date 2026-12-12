# Identity (M3)

Accounts, sign-in and sessions. Module `com.sobolarent.identity`. It plugs into the platform's
security (M2, [security.md](security.md)) by implementing `AuthenticatedUserLoader`.

| Part | What | Status |
|---|---|---|
| M3 A | sign-up, sign-in, refresh, sign-out, `/me`, password change, Sobola ID, first super admin (`V007`) | built |
| M3 B | lockout, per-IP limits, sessions list, log out everywhere, 10-session cap (`V008`) | built |
| M5 | email and phone verification, password reset, contact change, staff accounts | planned |

## Endpoints

| Endpoint | Who | Answers |
|---|---|---|
| `POST /api/v1/auth/register` | public | 201 + session (signs the new member in) |
| `POST /api/v1/auth/login` | public | 200 + session. `identifier` = email or Ugandan phone, any spelling |
| `POST /api/v1/auth/refresh` | public (the refresh token is the proof) | 200 + new session tokens |
| `POST /api/v1/auth/logout` | public (the refresh token is the proof) | 204, safe to repeat |
| `GET /api/v1/me` | any signed-in user | profile, roles, permissions, `mustChangePassword` |
| `POST /api/v1/me/password` | any signed-in user | 200 + a **new session**; body `{"currentPassword","newPassword"}` |
| `GET /api/v1/me/sessions` | any signed-in user | my devices, most recently used first: `id`, `startedAt`, `lastActiveAt`, `expiresAt`, `clientPlatform`, `userAgent`, `ipAddress` |
| `DELETE /api/v1/me/sessions/{id}` | any signed-in user | 204: signs that device out |
| `DELETE /api/v1/me/sessions` | any signed-in user | 204: log out everywhere, this device included |

Sign-up body: `{"firstName","lastName","email","phone","password"}`. Both email and phone are
required. Terms acceptance joins sign-up in M8.

A session answer:
```json
{ "accessToken": "...", "tokenType": "Bearer", "accessTokenExpiresAt": "...",
  "refreshToken": "...", "refreshTokenExpiresAt": "...",
  "user": { "id", "sobolaId", "firstName", "lastName", "email", "phone",
            "emailVerified", "phoneVerified", "roles": ["MEMBER"] } }
```

### How the refresh token travels
Clients send `X-Client-Platform: WEB | ANDROID | IOS`.
- **Mobile**: the refresh token is in the JSON body; send it back as `{"refreshToken": "..."}`.
  Store it in the Android Keystore or iOS Keychain.
- **Web**: the refresh token is an `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie
  named `__Secure-sobola_rt`, never in the body. Refresh and sign-out must come from an allowed
  origin (`CORS_ALLOWED_ORIGINS`), otherwise 403 `ORIGIN_NOT_ALLOWED`. Use `credentials: "include"`.

Every client: on a 401 from any API call, refresh once; if the refresh is 401, sign in again. After
a password change, replace the stored tokens with the ones in the answer.

### Error codes
| Code | Status | When |
|---|---|---|
| `AUTH_INVALID_CREDENTIALS` | 401 | wrong password or unknown account (identical on purpose) |
| `AUTH_REFRESH_TOKEN_INVALID` | 401 | refresh token unknown, expired, revoked or reused |
| `AUTH_TOO_MANY_ATTEMPTS` | 429 + `Retry-After` | too many wrong passwords for this email/phone, or on password change |
| `SESSION_NOT_FOUND` | 404 | not one of my live sessions (someone else's looks the same) |
| `ACCOUNT_SUSPENDED`, `ACCOUNT_DEACTIVATED` | 403 | only after a correct password |
| `EMAIL_ALREADY_REGISTERED`, `PHONE_ALREADY_REGISTERED` | 409 | |
| `STAFF_EMAIL_NOT_ALLOWED` | 422 | `@sobolarent.com` addresses cannot sign up |
| `PASSWORD_TOO_PERSONAL` | 422 | the password contains the name, email or phone |
| `CURRENT_PASSWORD_INCORRECT`, `PASSWORD_REUSED` | 422 | password change |
| `ORIGIN_NOT_ALLOWED` | 403 | web refresh or sign-out from another origin |

Plus the common `VALIDATION_FAILED` (400, every bad field in `errors[]`), `UNAUTHENTICATED`,
`PASSWORD_CHANGE_REQUIRED` and `RATE_LIMITED` (429 + `Retry-After`, the per-IP limits).

## Rules
- **Everyone who signs up is a MEMBER.** Being a tenant is a tenancy (a relationship to a unit),
  not a role. LANDLORD is granted when an application is approved and paid. Staff roles are given
  by admins (M5), never by sign-up.
- **One spelling stored**: email lower-case, phone `+256…`, so `Jane@X.com` and `jane@x.com`, or
  `0772…` and `+256 772…`, are the same account.
- **No user enumeration**: a wrong password and an unknown account get the same answer and take
  the same time (an unknown account still runs a bcrypt check against a dummy hash). Suspended or
  closed is only revealed after the correct password.
- **Passwords**: the platform policy (12+ characters, not common, 4+ different characters) plus
  "not your own name, email or phone". bcrypt, strength 12, hashed outside the database
  transaction. Hashes carry an algorithm prefix so they can be upgraded at the next sign-in.
- **Refresh rotation**: every refresh issues a new refresh token. The old one stays usable for
  30 seconds (retries, two tabs). Used again after that means it was copied: the whole session is
  revoked (`REUSE_DETECTED`) and audited `auth.refresh_token_reused`. Concurrent refreshes queue on
  a row lock instead of racing.
- **Session lifetimes** (runtime settings):

  | | Unused for | At most, from sign-in |
  |---|---|---|
  | Members | 7 days (`IDENTITY_MEMBER_SESSION_IDLE_DAYS`) | 30 days (`IDENTITY_MEMBER_SESSION_MAX_DAYS`) |
  | Staff | 12 hours (`IDENTITY_STAFF_SESSION_IDLE_HOURS`) | 7 days (`IDENTITY_STAFF_SESSION_MAX_DAYS`) |

  Each refresh token expires at the earlier of "issued + idle" and "session start + maximum".
- **Sign-out** ends this device's session; its access token lives on for at most 15 minutes.
- **Wrong-password lockout**, per typed email or phone (one key however it is spelled), whether or
  not an account exists, so a lockout reveals nothing. 5 wrong passwords within 15 minutes lock
  sign-in for 15 minutes, even with the right password; each lockout in a row doubles it, up to
  60 minutes; a day without a lockout starts over; a successful sign-in clears the count. Never
  permanent: that would let anyone lock a victim out for good. The phone still works while the
  email is locked. Failures are saved in their own transaction, so the failing request cannot roll
  them back. The current-password check of a signed-in user is throttled the same way, per account.
  Audited `auth.login_locked` (hashed key, never the email).
- **Per-IP limits**: 30 sign-ins a minute, 30 sign-ups an hour, 120 refreshes a minute. Generous
  on purpose: Ugandan mobile networks put many people behind one address. In production the
  address comes from Caddy's `X-Forwarded-For`. Kept in memory per server (Redis later).
- **Session cap**: at most 10 live sessions per account; a new sign-in beyond that signs out the
  least recently used device (`SESSION_LIMIT`).
- **Log out everywhere** revokes every refresh token and moves the token cut-off to now, so live
  access tokens stop too. Audited `auth.logged_out_everywhere`. Ending one device's session only
  revokes its refresh token.
- **Password change** needs the current password. It ends every session and moves the account's
  token cut-off to now, so live access tokens die too, and answers a fresh session for this
  device. It clears a forced password change.
- **First super admin**: set `APP_IDENTITY_BOOTSTRAP_ADMIN_EMAIL`, `_PASSWORD`, `_FIRST_NAME`,
  `_LAST_NAME` and `_PHONE` for one start. It runs only while no super admin exists, never promotes
  an existing account, needs a policy-compliant password, and that password must be changed at
  first sign-in: until then only `GET /me` and `POST /me/password` work. Remove the variables after.
- **Audit**: `user.registered`, `auth.login_succeeded`, `auth.password_changed`,
  `auth.refresh_token_reused`, `user.bootstrap_admin_created`.

## Sobola ID
`SBL-` + 7 random characters + 1 check character, shown as `SBL-XXXX-XXXX`.
- Random (`SecureRandom`, about 34 billion values), so the id space cannot be walked.
- Crockford base32: no I, L, O, U. Typed input is read generously: any case, spaces or dashes,
  prefix optional, O read as 0, I and L read as 1 (`SobolaId.normalize`).
- The check character (Luhn mod 32) catches every single mistyped character and almost every swap
  of two neighbours, before any database lookup.

## Data (`V007__identity_accounts.sql`)
- `user_account`: profile and status (`INVITED`, `ACTIVE`, `SUSPENDED`, `DEACTIVATED`). Never
  deleted. Email, phone and Sobola ID unique; phone may be null (staff, M5).
- `credential`: one row per user: bcrypt hash, `must_change_password`, `tokens_valid_after`. Kept
  apart so the hash is only loaded by code that checks it.
- `role`, `permission`, `role_permission`, `user_role`: natural keys (the code is the id). Seeded
  by migrations and **read-only for the app**. Lower `hierarchy_level` = more power.
  `AccountsIntegrationTest` keeps `permission` equal to `Permissions.java`.
- `refresh_token`: SHA-256 of each token, grouped by `family_id` (one family = one device session),
  with `session_started_at`, rotation and revocation. The family id is the session id in `/me/sessions`.
- `login_throttle` (`V008`): failed attempts per SHA-256 of the typed identifier (or `reauth:<user>`),
  the lock count and `locked_until`. Deleted on success.
- `V008` also gives `idempotency_key.user_id` its foreign key to `user_account`.

| Role | Level | Staff |
|---|---|---|
| SUPER_ADMIN | 0 | yes, every permission |
| PLATFORM_ADMIN | 10 | yes |
| SUPPORT_ADMIN, FINANCE_ADMIN, VERIFICATION_OFFICER | 20 | yes |
| CASE_OFFICER | 30 | yes |
| LANDLORD | 90 | no |
| MEMBER | 100 | no |

## Settings
`app.identity.*` (start-up): `refresh-reuse-grace` (30 s), `staff-email-domains`
(`sobolarent.com`), `bootstrap-admin.*`. Runtime settings: the four session lifetimes above,
`IDENTITY_MAX_SESSIONS_PER_USER` (10), `IDENTITY_LOGIN_MAX_FAILED_ATTEMPTS` (5),
`IDENTITY_LOGIN_LOCK_MINUTES` (15), `IDENTITY_LOGIN_LOCK_MAX_MINUTES` (60),
`IDENTITY_LOGIN_PER_IP_PER_MINUTE` (30), `IDENTITY_REGISTER_PER_IP_PER_HOUR` (30),
`IDENTITY_REFRESH_PER_IP_PER_MINUTE` (120).

## Postman
`postman/collections/M03-identity.postman_collection.json`. Run it top to bottom: it signs up a new
random member each run. Set `staffLogin`/`staffPassword` to also run "Login staff". The sign-up limit
(30 an hour per address) allows about six full runs an hour; restarting the app resets it.

## Concepts used here
- **Role vs relationship**: a role is platform-wide ("may create properties"); a relationship is
  scoped ("tenant of unit 4B"). Modelling tenancy as a role would go stale when a lease ends.
- **Slow work outside transactions**: bcrypt runs before the transaction opens, so it never holds a
  pooled database connection.
- **`noRollbackFor`**: the reuse path throws, yet its revocation and audit entry must commit.
- **Pessimistic lock** (`SELECT … FOR UPDATE`) on the presented refresh token: concurrent refreshes
  queue instead of racing.
- **CSRF**: browsers send cookies by themselves, so cookie-authenticated endpoints check the origin.
