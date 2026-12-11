# Feature 2: Identity

Accounts, sign-in and sessions. Package `feature/identity`. Decisions I0–I13, R1–R7 and P5 from
the product plan, C1–C11 for recovery (all 3 Nov 2026), and T1–T10 for staff (4 Nov 2026).

| Slice | Branch | Status |
|---|---|---|
| 2a accounts: register, login, refresh, logout, `/me`, bootstrap admin | `feature/identity-accounts` | merged (#10) |
| 2b protection: lockout, rate limits, suspend/reactivate, log out everywhere, sessions list | `feature/identity-protection` | merged (#11) |
| member role + random Sobola ID (V6) | `feature/identity-member-role` | merged (#12) |
| 2c recovery: email + phone verification, password reset/change, contact change (V7) | `feature/identity-recovery` | merged (#13) |
| 2d staff: invitations, roles, deactivation, forced password change, super admin cap, phone release, lookup (V8) | `feature/identity-staff` | merged (#14) |
| 2e staff two-factor sign-in (T10) | | **before the first deploy** |

## API (slice 2a)

| Endpoint | Auth | Returns |
|---|---|---|
| `POST /api/v1/auth/register` | public | 201 + session (signs the new member in) |
| `POST /api/v1/auth/login` | public | session. `identifier` = email or Uganda phone, any format |
| `POST /api/v1/auth/refresh` | public (refresh token is the proof) | new session tokens |
| `POST /api/v1/auth/logout` | public (refresh token is the proof) | 204, idempotent |
| `GET /api/v1/me` | any signed-in user | profile, roles, permissions, `photo` links (or null) |
| `PUT /api/v1/me/photo` · `DELETE /api/v1/me/photo` | signed in | set (`{"fileId"}` of a `PROFILE_PHOTO` upload) or remove the profile photo; see [files.md](files.md) |

### Slice 2b

| Endpoint | Auth | Returns |
|---|---|---|
| `GET /api/v1/me/sessions` | signed in | my live sessions (devices), most recent first |
| `DELETE /api/v1/me/sessions/{id}` | signed in | 204; ends one of my sessions (404 if not mine) |
| `DELETE /api/v1/me/sessions` | signed in | 204; **log out everywhere**, this access token included |
| `POST /api/v1/admin/users/{id}/suspend` | `user:suspend` | 204; body `{"reason": "..."}` |
| `POST /api/v1/admin/users/{id}/reactivate` | `user:reactivate` | 204; body `{"reason": "..."}` |
| `DELETE /api/v1/admin/users/{id}/sessions` | `user:force-logout` | 204; body `{"reason": "..."}` |

Staff act only on accounts **strictly below** their own hierarchy level, never their own.

### Slice 2c

| Endpoint | Auth | Returns |
|---|---|---|
| `POST /api/v1/me/verification/email` · `/phone` | signed in | 202 code sent · 204 already verified · 429 `VERIFICATION_SEND_LIMIT` |
| `POST /api/v1/me/verification/email/confirm` · `/phone/confirm` | signed in | 204; body `{"code":"123456"}` |
| `POST /api/v1/auth/password/forgot` | public | **always** 202; body `{"identifier": email or phone}` |
| `POST /api/v1/auth/password/reset` | public | 204; body `{"identifier","code","newPassword"}`; every session ends |
| `POST /api/v1/me/password` | signed in | 200 + a **new session**; body `{"currentPassword","newPassword"}` |
| `POST /api/v1/me/email` · `/me/phone` | signed in | 202; body `{"password","newEmail"}` / `{"password","newPhone"}` |
| `POST /api/v1/me/email/confirm` · `/me/phone/confirm` | signed in | 200 + a **new session**; body `{"code"}` |

### Slice 2d

| Endpoint | Auth | Returns |
|---|---|---|
| `POST /api/v1/admin/staff` | `staff:create` | 201 + account (`INVITED`); body `{"firstName","lastName","email","phone"?,"roles":[...]}` |
| `GET /api/v1/admin/staff?page&size&sort` | `user:read` | page of staff accounts; sort `createdAt`, `lastName`, `email` |
| `POST /api/v1/admin/staff/{id}/invitation` | `staff:create` | 204; a fresh link, the old one stops working |
| `PUT /api/v1/admin/staff/{id}/roles` | `staff:manage-roles` | 200 + account; body `{"roles":[...],"reason"}` (the full new set) |
| `POST /api/v1/admin/staff/{id}/deactivate` | `staff:deactivate` | 204; body `{"reason"}`; permanent |
| `POST /api/v1/auth/staff-invitation/accept` | public | 204; body `{"token","password"}`; then sign in normally |
| `GET /api/v1/admin/users/{id}` | `user:read` | account as staff see it (audited `user.viewed`) |
| `POST /api/v1/admin/users/lookup` | `user:read` | account; body with exactly one of `sobolaId`, `email`, `phone` (audited) |
| `POST /api/v1/admin/users/{id}/release-phone` | `user:release-phone` | 204; body `{"reason"}` |

The lookup is a POST so emails and phone numbers never sit in URLs (and so in proxy logs).
The invitation email links to `STAFF_INVITATION_URL` + `#token=...`; the web page reads the
token from the fragment and posts it to `accept`.

While `mustChangePassword` is true (the bootstrap admin), every endpoint answers 403
`PASSWORD_CHANGE_REQUIRED` except `GET /me`, `POST /me/password`, `/me/sessions/**` and the public
ones. `phone` can now be `null` in `/me` and in sessions (staff without one, released numbers).

Endpoints that answer with a new session end every other session. Clients must replace the
stored tokens with the ones in the response (web: the cookie is replaced automatically).
`/me` and the session's `user` now include `phoneVerified`.

Clients send `X-Client-Platform: WEB | ANDROID | IOS`.

- **Mobile**: the refresh token is in the JSON body; send it back as `{"refreshToken": "..."}`.
  Store it in the Android Keystore / iOS Keychain.
- **Web**: the refresh token is an `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie
  (`__Secure-sobola_rt`), never in the body. Refresh/logout must come from an allowed origin
  (`CORS_ALLOWED_ORIGINS`), otherwise 403 `ORIGIN_NOT_ALLOWED`. Use `credentials: "include"`.

Every client: on any 401 from an API call, refresh once; if the refresh is 401, sign in again.

### Error codes

`AUTH_INVALID_CREDENTIALS` (wrong password and unknown account are identical on purpose),
`AUTH_REFRESH_TOKEN_INVALID`, `ACCOUNT_SUSPENDED`, `ACCOUNT_DEACTIVATED`,
`EMAIL_ALREADY_REGISTERED`, `PHONE_ALREADY_REGISTERED`, `STAFF_EMAIL_NOT_ALLOWED`,
`ORIGIN_NOT_ALLOWED`, `AUTH_TOO_MANY_ATTEMPTS` (429 + `Retry-After`), `USER_NOT_FOUND`,
`SESSION_NOT_FOUND`, `ACCOUNT_STATUS_CONFLICT`, `CANNOT_MANAGE_OWN_ACCOUNT`,
`TARGET_NOT_BELOW_YOUR_LEVEL`, `VERIFICATION_CODE_INVALID`, `VERIFICATION_CODE_EXPIRED` (request a new
code), `VERIFICATION_SEND_LIMIT` (429), `CURRENT_PASSWORD_INCORRECT`, `PASSWORD_REUSED`,
`PASSWORD_TOO_PERSONAL`, `CONTACT_UNCHANGED`, `STAFF_EMAIL_REQUIRED`, `ROLE_UNKNOWN`, `ROLE_NOT_STAFF`,
`ROLE_NOT_BELOW_YOUR_LEVEL` (403), `SUPER_ADMIN_LIMIT_REACHED` (409), `LAST_SUPER_ADMIN` (409),
`NOT_A_STAFF_ACCOUNT`, `INVITATION_INVALID`, `NO_PHONE_ON_ACCOUNT` (409); common `EMAIL_NOT_VERIFIED` /
`PHONE_NOT_VERIFIED` (403, from verification-gated actions), `PASSWORD_CHANGE_REQUIRED` (403), plus the common `VALIDATION_FAILED` (with `errors[]`) and
`RATE_LIMITED` (429 + `Retry-After`).

## Data model (V4__identity.sql)

- `users`: profile + status. Email stored lower-case, phone as `+256…`, both unique. Never
  deleted (`DEACTIVATED`). Public id `sobola_id`, e.g. `SBL-7K3M-9QX2` (see Sobola ID below).
- `credentials`: one row per user (same id): bcrypt hash, `must_change_password`,
  `tokens_valid_after`. Kept apart so the hash is only loaded by code that checks it.
- `roles`, `permissions`, `role_permissions`, `user_roles`: natural keys (the code is the id).
  Seeded by migrations and **read-only for the app role**. A lower `hierarchy_level` = more
  power. `IdentitySeedIntegrationTest` keeps `permissions` equal to `Permissions.java`.
- `verification_codes` (V7): one row per code sent: purpose, channel, target, HMAC of the code,
  expiry, attempts, how it ended. Rows are kept; the send limits count them.
- `staff_invitations` (V8): SHA-256 of each invitation token, who invited, 72 h expiry, how it
  ended (`ACCEPTED`, `REPLACED`, `REVOKED`). At most one open per person.
- V8 also makes `users.phone` nullable (unique still: NULLs never clash), adds status `INVITED`,
  the `CASE_OFFICER` role (level 30) and five permissions.
- `refresh_tokens`: SHA-256 of each token, grouped by `family_id` (one family = one device
  session), with rotation and revocation timestamps.

## Who is what (R1–R3, V6)

- Everyone who signs up is a **MEMBER**. Signing up never makes anyone a tenant or a landlord.
- **Tenant** is not a role: it is a tenancy (a relationship to a unit), owned by the Tenancy
  feature and checked in its use cases.
- **LANDLORD** is a role, granted when a landlord application is approved and the subscription is
  paid. Ownership of a given property is still checked per property.
- Staff roles are created by admins, never by sign-up.

## Staff (T1–T10, V8)

| Role | Level | Staff permissions (besides `audit:read`) |
|---|---|---|
| SUPER_ADMIN | 0 | everything; at most **2** live holders |
| PLATFORM_ADMIN | 10 | settings, suspend/reactivate/force-logout, `staff:*`, `user:read`, `user:release-phone` |
| SUPPORT_ADMIN | 20 | suspend, force-logout, `user:read`, `user:release-phone` |
| FINANCE_ADMIN, VERIFICATION_OFFICER | 20 | `user:read` |
| CASE_OFFICER | 30 | `user:read` (case permissions arrive with the Cases feature) |

- **Separate accounts** (T5): staff use an `@sobolarent.com` address (and may only change it to
  another one), never hold MEMBER, and their phone is optional, so their personal number stays
  free for their own member account.
- **Invitation** (T2): the account starts `INVITED` with no password. The invitee sets one through
  a link valid 72 h, which also verifies the email. The admin never knows the password.
- **Hierarchy** (T1): you invite with, grant and remove only roles below your own level, and act
  only on accounts below you. Exception (T3): a super admin may make another super admin (within
  the cap), and may change the roles of or deactivate another super admin, never themselves.
  Suspension keeps the strict rule.
- **Cap** (T3): checked under a Postgres advisory lock, so two simultaneous promotions cannot both
  take the last place. Deactivated accounts do not count.
- **Role changes** apply on the next request (the snapshot is evicted at commit).
- **Deactivation** is permanent: sessions end, an open invitation dies, the row and its roles stay
  for history. The email stays taken.
- **Phone release** (T8): the number leaves the account with its verification, every live code
  sent to it ends (a pending SMS reset code would otherwise reach the new holder), sessions end,
  and the old owner is emailed. They sign in by email and add their new number with `/me/phone`.
- **Staff 2FA** (T10) is deferred, and is a **gate before production**.

## Sobola ID (P5, V6)

`SBL-` + 7 random characters + 1 check character, shown as `SBL-XXXX-XXXX`.

- Random (`SecureRandom`, about 34 billion values), so the id space cannot be walked.
- Crockford base32: no I, L, O, U. Typed input is read generously: any case, spaces or dashes,
  prefix optional, O read as 0, I and L read as 1 (`SobolaId.normalize`).
- The check character (Luhn mod 32) catches every single mistyped character and almost every
  swap of two neighbours, before any database lookup.
- Unique index plus an existence check on issue; a clash with a concurrent sign-up is retried once.
- V6 converted earlier sequential ids and added a format check constraint.

## Codes and recovery (C1–C11)

- **Codes**: 6 digits, valid 15 min, 5 wrong tries and the code is dead. A new code replaces the
  previous one for the same purpose. A code works only for its purpose and account.
- **Storage**: only HMAC-SHA256(secret, account + purpose + code). Secret:
  `VERIFICATION_CODE_SECRET` (32+ bytes; the dev profile has a fallback, prod refuses to start
  without it).
- **Send limits** (runtime settings): 60 s between sends per purpose, 5 per hour per purpose,
  10 SMS per number per day; per IP, 10 forgot and 30 reset requests per hour.
- **Sign-up** sends the email and the SMS code automatically, after commit.
- **Forgot**: same 202 for unknown, suspended or closed accounts and for limited requests; the
  code goes to the channel typed (email gets email, phone gets SMS), verified or not.
- **Reset**: the code is checked first (before that every answer is "code invalid"); then the
  new password must pass the policy, not contain the member's details, and differ from the
  current one. Success ends every session, lifts the sign-in lockout, verifies the channel that
  received the code, and sends a "password changed" notice to the OTHER channel.
- **Change password / contact**: re-authentication with the current password, throttled like
  sign-in. Contact change is pending until the code from the NEW address confirms it; the old
  address keeps working until then and is told afterwards.
- **Gating** (C10): `CurrentUser.requireVerifiedEmail()` / `requireVerifiedPhone()` give 403
  with a precise code. Confirming a code evicts the cached snapshot, so it applies immediately.
- **Delivery**: `IdentityMessages` queues every message in the notification outbox inside the
  same transaction (all CRITICAL), so a committed code can no longer be lost. See
  [notifications.md](notifications.md).

## Rules worth knowing

- **Brute force, two layers.** Per typed email/phone (`login_throttle`, V5): 5 failures in 15 min
  lock it for 15 min, doubling per consecutive lockout up to 60 min, forgiven after a quiet day,
  cleared by a successful sign-in; unknown identifiers are throttled identically. Per client IP
  (`RateLimitFilter`, in memory): 30 logins/min, 30 sign-ups/hour, 120 refreshes/min, generous
  because carriers share IPs. All six numbers are runtime **settings** (`IdentitySettings`).
- **Ending sessions** (log out everywhere, suspension, force logout) revokes every refresh token
  AND moves `tokens_valid_after` to now, so live access tokens die too (immediately on this
  instance, within 60 s on others).

- **Refresh rotation**: every refresh issues a new refresh token. The old one stays usable for
  30 s (retries, two tabs). Used again after that = copied = the whole family is revoked
  (`REUSE_DETECTED`, audited `auth.refresh_token_reused`).
- **Session cap**: 10 live sessions per user; the oldest ends (`SESSION_LIMIT`).
- **Logout** ends this device's session; its access token lives on for at most 15 minutes.
- **Suspension** blocks login and refresh immediately and rejects live access tokens within the
  60 s snapshot cache.
- **Staff addresses** (`@sobolarent.com`, configurable) cannot self-register.
- **First super admin**: set `APP_IDENTITY_BOOTSTRAP_ADMIN_EMAIL`, `_PASSWORD`, `_FIRST_NAME`,
  `_LAST_NAME`, `_PHONE` for one start; never promotes an existing account; nothing but the
  password change works until the password is changed (T4).

## Concepts used here

- **Role vs relationship**: a role is platform-wide ("may create properties"); a relationship is
  scoped ("tenant of unit 4B"). Modelling tenancy as a role would go stale when a lease ends.
- **Check character**: one extra symbol computed from the others, so typos are caught locally.
- **HMAC for short codes**: a million possible codes are reversed instantly from a plain hash;
  with an HMAC, a stolen database is useless without the server's key.
- **Check, then consume**: a code is checked in its own transaction (wrong guesses always
  count) and used up only in the transaction that applies the change, so a failure in between
  never wastes it.
- **Transactional outbox**: messages are saved inside the transaction and delivered after it
  commits, so a rolled-back action never sends anything and a committed one is never lost.

- **User enumeration**: answers and timing must not reveal which accounts exist; unknown accounts
  still run a bcrypt check against a dummy hash.
- **Slow work outside transactions**: bcrypt runs before the transaction opens so it never holds
  a pooled connection.
- **Pessimistic lock** (`SELECT … FOR UPDATE`) on the presented refresh token: concurrent
  refreshes queue instead of racing.
- **`noRollbackFor`**: the reuse path throws, yet its revocation and audit entry must commit.
- **Canonical forms**: store one spelling of an email/phone so uniqueness and lookups are exact.
- **Natural vs surrogate keys**: fixed vocabularies (roles, permissions) are keyed by their code.
- **CSRF**: cookies are sent automatically by browsers, so cookie-authenticated endpoints check
  the request's origin.
- **Mutation check**: the grace-period rule, the peer-hierarchy rule and the lock check were each
  broken on purpose once; tests failed every time.
- **Token bucket**: a bucket of N tokens refilling at N per period; each request takes one.
- **REQUIRES_NEW**: a failed sign-in is recorded in its own transaction so the failure that
  follows cannot roll it back.
- **Upsert-then-lock**: `INSERT ... ON CONFLICT DO NOTHING`, then `SELECT ... FOR UPDATE`, so
  concurrent first failures neither collide nor get lost.
- **Two-layer authorization**: the permission says you may suspend *someone*; the hierarchy says
  *whom*.
- **Forward-only migrations**: V5 adds to V4 instead of editing it, because V4 is already applied.
- **Advisory lock**: a named lock with no row behind it, held until the transaction ends. It
  makes "count, then insert" rules (the super admin cap; later, plan limits) safe under races.
- **URL fragment**: the part after `#` never leaves the browser, so an invitation token there
  stays out of server logs and `Referer` headers.
- **Recycled numbers**: networks reassign unused SIM numbers. A phone is proof of a *number*,
  not a *person*, so releasing one must also kill everything that would still be sent to it.
