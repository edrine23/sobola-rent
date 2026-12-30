# Identity (M3, M5)

Accounts, sign-in and sessions. Module `com.sobolarent.identity`. It plugs into the platform's
security (M2, [security.md](security.md)) by implementing `AuthenticatedUserLoader`, and sends
its codes and alerts through `NotificationsApi` ([notifications.md](notifications.md)). Other
modules read accounts, and record a verified national ID, through `IdentityApi` (M7).

| Part | What | Status |
|---|---|---|
| M3 A | sign-up, sign-in, refresh, sign-out, `/me`, password change, Sobola ID, first super admin (`V007`) | built |
| M3 B | lockout, per-IP limits, sessions list, log out everywhere, 10-session cap (`V008`) | built |
| M5 A | one-time codes: email and phone verification, password reset, contact change (`V010`) | built |
| M5 B | staff accounts and invitations, admin actions on accounts (`V011`) | built |
| M7 | `IdentityApi` for other modules; `identityVerified` and the names from the card (`V014`) | built |
| M8 | sign-up accepts the terms (`SignUpTerms`, implemented by legal); `IdentityApi.activeMembersAfter` | built |

## Endpoints

| Endpoint | Who | Answers |
|---|---|---|
| `POST /api/v1/auth/register` | public | 201 + session (signs the new member in) |
| `POST /api/v1/auth/login` | public | 200 + session. `identifier` = email or Ugandan phone, any spelling |
| `POST /api/v1/auth/refresh` | public (the refresh token is the proof) | 200 + new session tokens |
| `POST /api/v1/auth/logout` | public (the refresh token is the proof) | 204, safe to repeat |
| `GET /api/v1/me` | any signed-in user | profile, roles, permissions, `mustChangePassword`, `identityVerified` (M7), `photo` (links, or null) |
| `PUT /api/v1/me/photo`, `DELETE /api/v1/me/photo` | any signed-in user | set or remove my profile photo (M6, see [files](files.md)) |
| `POST /api/v1/me/password` | any signed-in user | 200 + a **new session**; body `{"currentPassword","newPassword"}` |
| `GET /api/v1/me/sessions` | any signed-in user | my devices, most recently used first: `id`, `startedAt`, `lastActiveAt`, `expiresAt`, `clientPlatform`, `userAgent`, `ipAddress` |
| `DELETE /api/v1/me/sessions/{id}` | any signed-in user | 204: signs that device out |
| `DELETE /api/v1/me/sessions` | any signed-in user | 204: log out everywhere, this device included |
| `POST /api/v1/me/verification/email` and `/phone` | any signed-in user | 202 a code is on its way; 204 already verified, nothing sent |
| `POST /api/v1/me/verification/email/confirm` and `/phone/confirm` | any signed-in user | 204; body `{"code"}`. Safe to repeat once verified |
| `POST /api/v1/auth/password/forgot` | public | always 202; body `{"identifier"}` (email or phone) |
| `POST /api/v1/auth/password/reset` | public | 204; body `{"identifier","code","newPassword"}`. Then sign in |
| `POST /api/v1/me/email` | any signed-in user | 202: a code goes to the new address; body `{"password","newEmail"}` |
| `POST /api/v1/me/phone` | any signed-in user | 202: an SMS code goes to the new number; body `{"password","newPhone"}` |
| `POST /api/v1/me/email/confirm` and `/phone/confirm` | any signed-in user | 200 + a **new session**; body `{"code"}` |
| `POST /api/v1/auth/staff-invitation/accept` | public (the token is the proof) | 204; body `{"token","password"}`. Then sign in |
| `POST /api/v1/admin/staff` | `staff:create` | 201 + account (`INVITED`); body `{"firstName","lastName","email","phone"?,"roles":[...]}` |
| `GET /api/v1/admin/staff?page&size&sort` | `user:read` | page of staff accounts; sort `createdAt`, `lastName`, `email` |
| `POST /api/v1/admin/staff/{id}/invitation` | `staff:create` | 204; a new link, the old one stops working |
| `PUT /api/v1/admin/staff/{id}/roles` | `staff:manage-roles` | 200 + account; body `{"roles":[...],"reason"}` (the complete new set) |
| `POST /api/v1/admin/staff/{id}/deactivate` | `staff:deactivate` | 204; body `{"reason"}`; permanent |
| `GET /api/v1/admin/users/{id}` | `user:read` | the account as staff see it (audited `user.viewed`) |
| `POST /api/v1/admin/users/lookup` | `user:read` | the account; body with exactly one of `sobolaId`, `email`, `phone` (audited) |
| `POST /api/v1/admin/users/{id}/suspend` | `user:suspend` | 204; body `{"reason"}` |
| `POST /api/v1/admin/users/{id}/reactivate` | `user:reactivate` | 204; body `{"reason"}` |
| `DELETE /api/v1/admin/users/{id}/sessions` | `user:force-logout` | 204; body `{"reason"}` |
| `POST /api/v1/admin/users/{id}/release-phone` | `user:release-phone` | 204; body `{"reason"}` |

Every admin endpoint also applies the staff hierarchy (below). The lookup is a POST so emails and
phone numbers never sit in URLs, and so in proxy logs. The invitation email links to
`STAFF_INVITATION_URL#token=...`; the web page reads the token from the fragment and posts it to
`accept`.

Sign-up body: `{"firstName","lastName","email","phone","password","termsVersion","privacyVersion"}`.
Both email and phone are required. The two versions are the Terms of Service and Privacy Notice the
person was shown (`GET /legal/{slug}/current`): signing up accepts them, in the same transaction,
through identity's `SignUpTerms` port, which the legal module implements (ADR 0005). A stale
version is 409 `LEGAL_VERSION_OUTDATED`; no published terms is 503 `LEGAL_TERMS_UNAVAILABLE`; either
way no account is created. See [legal.md](legal.md).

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
| `VERIFICATION_CODE_INVALID` | 422 | wrong code; try again (also a reset for an unknown account) |
| `VERIFICATION_CODE_EXPIRED` | 422 | no usable code: expired, used, replaced or out of tries. Ask for a new one |
| `VERIFICATION_SEND_LIMIT` | 429 + `Retry-After` | a code was sent too recently, or too many were sent |
| `NO_PHONE_ON_ACCOUNT` | 409 | phone verification for an account without a phone |
| `CONTACT_UNCHANGED` | 422 | the new email or phone is the current one |
| `STAFF_EMAIL_REQUIRED` | 422 | staff accounts use (and may only move to) an organisation address |
| `USER_NOT_FOUND` | 404 | no account with this id, Sobola ID, email or phone |
| `ACCOUNT_STATUS_CONFLICT` | 409 | the account's state does not allow it (suspend a suspended account, re-invite an accepted one) |
| `NOT_A_STAFF_ACCOUNT` | 422 | a staff-only action on a member |
| `INVITATION_INVALID` | 422 | the link is unknown, used, replaced or expired |
| `ROLE_UNKNOWN`, `ROLE_NOT_STAFF` | 422 | staff accounts hold staff roles only |
| `ROLE_NOT_BELOW_YOUR_LEVEL` | 403 | a role at or above your own level |
| `SUPER_ADMIN_LIMIT_REACHED`, `LAST_SUPER_ADMIN` | 409 | at most 2 live super admins, never none |
| `CANNOT_ACT_ON_OWN_ACCOUNT`, `TARGET_NOT_BELOW_YOUR_LEVEL` | 403 | the staff hierarchy (platform codes) |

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
- **One-time codes** (6 digits, `SecureRandom`):
  - Valid **15 minutes**, **5 tries**: the fifth wrong guess ends the code, so at most 5 guesses
    out of a million. A malformed code (not 6 digits) is a 400 and costs no try.
  - Stored only as **HMAC-SHA256** of `userId:purpose:code` under `VERIFICATION_CODE_SECRET`, never
    the code. A plain hash of a 6-digit code would be reversed at once by anyone with a copy of the
    database; the key is not in the database.
  - A code works only for its **own account and purpose** (an email-verification code cannot reset
    a password) and proves only the **address it was sent to**: if the account's address changed
    since, it verifies nothing.
  - One live code per account and purpose; a new one replaces the old (`REPLACED`).
  - **Send limits**: 60 s between codes for one purpose, 5 an hour per account and purpose, and at
    most 10 code SMS a day to one number across all accounts (SMS cost money and are the abuse
    target). A wrong guess is saved in its own transaction, like a wrong password.
  - Every code message says how long it lasts and that staff never ask for it. Codes and alerts
    are CRITICAL messages, so they go before everything else and bypass the daily SMS cap.
- **Sign-up** sends the first email and SMS codes. Nothing is gated on verification yet; later
  milestones (landlord applications, payments) will ask for a verified phone.
- **Password reset**:
  - `forgot` always answers 202: an unknown identifier, a suspended or closed account, or a send
    limit all silently send nothing, so it cannot be used to find out who has an account. The code
    goes to what was typed: an email address gets an email, a phone an SMS, verified or not.
  - `reset` checks the code **first**: before that, every answer is "code invalid", so nobody can
    test passwords against an account or learn that it exists. Then the new password's rules
    (policy, not personal, not the current one; a refused password keeps the code alive).
  - A reset ends every session and moves the token cut-off (live access tokens stop too), marks the
    channel the code went to as verified, lifts the sign-in lockout of the account's email and
    phone, and warns the **other** channel ("your password was changed"): if a recycled SIM was
    used to take over the account, the real owner hears about it by email.
  - Per-IP limits: 10 `forgot` and 30 `reset` an hour.
- **Contact change** (email or phone) in two steps:
  - Request: the current password (throttled like sign-in), then a code goes to the **new**
    address. Nothing changes yet, so a typo cannot lock anyone out.
  - Confirm: the code applies the change, the new value counts as verified, the **old** address is
    told (masked new value), every session ends (`CONTACT_CHANGED`, live access tokens included) and
    this device gets a new session in the answer.
  - The new value must be free (checked again at confirmation, and by the unique index if two
    people race), not the current one, and keep members off `@sobolarent.com` and staff on it.
  - Adding a phone to an account without one uses the same flow; nobody is warned then.
- **Staff accounts**:
  - Separate from personal ones: an organisation (`@sobolarent.com`) address, kept for good (a
    staff account may only move to another organisation address), staff roles only (never MEMBER
    or LANDLORD), and an optional phone, so the person's own number stays free for their member
    account.
  - **Invitation**: the account starts `INVITED`, with no password, and the invitee chooses one
    through a link valid **72 hours**, which also verifies the email. The admin never knows the
    password. Only the SHA-256 of the token is stored; one open link per person; a new one replaces
    the old. Accepting is limited to 30 tries an hour per address.
  - **Role changes** send the complete new set and take effect on the account's next request.
  - **Deactivation** is permanent: every session ends, an open link dies, the row and its roles
    stay for history and the email stays taken.
- **Staff hierarchy**, on every admin action: never your own account, and only accounts below your
  level (lower `hierarchy_level` is more power; members and landlords are below every staff role).
  You grant and remove only roles below your level. One exception: a super admin may make another
  super admin (within the cap), and change the roles of or close another super admin. Suspending,
  viewing and the other account actions keep the strict rule. Levels are read fresh from the
  database, not from the 60-second user cache, so a role just removed stops counting at once.
- **Super admin cap**: at most **2** live (not deactivated) super admins, and never none. Checked
  under a Postgres advisory lock, so two simultaneous appointments cannot both take the last place.
- **Account actions** need a reason, kept in the audit log:
  - **Suspend** (ACTIVE only): every session ends, live access tokens included; sign-in answers
    `ACCOUNT_SUSPENDED`. **Reactivate** (SUSPENDED only) lets the person sign in again.
  - **Sign out everywhere**: every session ends; the account stays usable.
  - **Release a phone** the network gave to someone else: the number leaves the account with its
    verification, every live code sent to it ends (a pending SMS reset code would otherwise reach
    the new holder), every session ends, and the owner is emailed. They sign in by email and add
    their new number with `POST /me/phone`. The number can then be registered by its new holder.
  - **View and look up** are audited (`user.viewed`, with how the account was found).
- **Who may do what** (`V011`):

  | Role | Staff and account permissions |
  |---|---|
  | SUPER_ADMIN, PLATFORM_ADMIN | `staff:create`, `staff:manage-roles`, `staff:deactivate`, `user:read`, `user:suspend`, `user:reactivate`, `user:force-logout`, `user:release-phone` |
  | SUPPORT_ADMIN | `user:read`, `user:suspend`, `user:force-logout`, `user:release-phone` |
  | FINANCE_ADMIN, VERIFICATION_OFFICER, CASE_OFFICER | `user:read` |
- **First super admin**: set `APP_IDENTITY_BOOTSTRAP_ADMIN_EMAIL`, `_PASSWORD`, `_FIRST_NAME`,
  `_LAST_NAME` and `_PHONE` for one start. It runs only while no super admin exists, never promotes
  an existing account, needs a policy-compliant password, and that password must be changed at
  first sign-in: until then only `GET /me` and `POST /me/password` work. Remove the variables after.
- **Audit**: `user.registered`, `auth.login_succeeded`, `auth.password_changed`,
  `auth.refresh_token_reused`, `user.bootstrap_admin_created`, `user.verification_code_sent`,
  `user.email_verified`, `user.phone_verified`, `auth.password_reset_requested`,
  `auth.password_reset`, `user.contact_change_requested`, `user.email_changed`,
  `user.phone_changed` (old and new values masked), `staff.invited`, `staff.invitation_resent`,
  `staff.invitation_accepted`, `staff.roles_changed` (before, after, reason), `staff.deactivated`,
  `user.viewed`, `user.suspended`, `user.reactivated`, `user.sessions_ended`, `user.phone_released`.
- **Messages** (templates in `messages.properties`, `notification.identity.*`):
  `identity.verification_code`, `identity.email_change_code`, `identity.password_reset_code`,
  `identity.password_changed`, `identity.email_changed`, `identity.phone_changed`,
  `identity.staff_invitation`, `identity.phone_released`.

## For other modules: `IdentityApi` (M7)

```java
identityApi.findAccount(userId);   // MemberAccount: names, email, phone, active, email/phone/identity verified, staff
identityApi.activeMembersAfter(IdentityApi.FIRST, 200); // active members (never staff) in id order, for messages to everyone (M8)
identityApi.recordVerifiedIdentity(userId, givenNames, surname, verifiedAt); // verification approved
identityApi.clearVerifiedIdentity(userId);                                   // verification revoked
```

Every method joins the caller's transaction; identity stays the only writer of `user_account`.
Approval replaces the first and last name with the given names and surname on the card and sets
`identity_verified_at`; revocation clears it and keeps the names. `identityVerified` also appears
in `GET /me`, in the account returned with a session, and in the admin account view. See
[verification.md](verification.md).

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
- `verification_code` (`V010`): one row per code **sent**, kept after use because the send limits
  count them: account, purpose, channel, target (the canonical address it went to), the HMAC,
  expiry, tries, and how it ended (`USED`, `REPLACED`, `TOO_MANY_ATTEMPTS`, `REVOKED`). A partial
  unique index allows one live code per account and purpose. `V010` also adds `CONTACT_CHANGED` to
  the refresh-token revoke reasons.
- `staff_invitation` (`V011`): SHA-256 of each invitation token, who invited, 72-hour expiry, how it
  ended (`ACCEPTED`, `REPLACED`, `REVOKED`). At most one open per person. `V011` also adds the eight
  staff and account permissions and their role grants.
- `user_account.photo_file_id` (`V013`, M6) and `user_account.identity_verified_at` (`V014`, M7).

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
(`sobolarent.com`), `bootstrap-admin.*`, `verification-code-secret` (`VERIFICATION_CODE_SECRET`, at
least 32 bytes; the app refuses to start without it; dev has a fallback). Changing it makes every
live code fail, which only means asking for a new one. `staff-invitation-url`
(`STAFF_INVITATION_URL`, an http(s) address without `#`; required; dev defaults to
`http://localhost:3000/staff/invitation`). Runtime settings: the four session lifetimes above,
`IDENTITY_MAX_SESSIONS_PER_USER` (10), `IDENTITY_LOGIN_MAX_FAILED_ATTEMPTS` (5),
`IDENTITY_LOGIN_LOCK_MINUTES` (15), `IDENTITY_LOGIN_LOCK_MAX_MINUTES` (60),
`IDENTITY_LOGIN_PER_IP_PER_MINUTE` (30), `IDENTITY_REGISTER_PER_IP_PER_HOUR` (30),
`IDENTITY_REFRESH_PER_IP_PER_MINUTE` (120), `IDENTITY_CODE_RESEND_COOLDOWN_SECONDS` (60),
`IDENTITY_CODE_MAX_SENDS_PER_HOUR` (5), `IDENTITY_CODE_MAX_SMS_PER_NUMBER_PER_DAY` (10),
`IDENTITY_PASSWORD_FORGOT_PER_IP_PER_HOUR` (10), `IDENTITY_PASSWORD_RESET_PER_IP_PER_HOUR` (30),
`IDENTITY_INVITATION_ACCEPT_PER_IP_PER_HOUR` (30).

## Postman
`postman/collections/M03-identity.postman_collection.json`. Run it top to bottom: it signs up a new
random member each run. Set `staffLogin`/`staffPassword` to also run "Login staff". The sign-up limit
(30 an hour per address) allows about six full runs an hour; restarting the app resets it.

`postman/collections/M05-identity-staff.postman_collection.json`: verification, password recovery,
contact change, staff and account actions (the admin folders need `staffLogin`/`staffPassword` of a
super or platform admin). Codes are read by hand from Mailpit (http://localhost:8025) or, for SMS, the
app log (`[LOG SMS]`), and pasted into the `emailCode`/`smsCode` variables.

## Concepts used here
- **Role vs relationship**: a role is platform-wide ("may create properties"); a relationship is
  scoped ("tenant of unit 4B"). Modelling tenancy as a role would go stale when a lease ends.
- **Slow work outside transactions**: bcrypt runs before the transaction opens, so it never holds a
  pooled database connection.
- **`noRollbackFor`**: the reuse path throws, yet its revocation and audit entry must commit.
- **Pessimistic lock** (`SELECT … FOR UPDATE`) on the presented refresh token: concurrent refreshes
  queue instead of racing.
- **CSRF**: browsers send cookies by themselves, so cookie-authenticated endpoints check the origin.
- **HMAC vs hash**: a keyed hash cannot be brute-forced offline without the key, which is what a
  tiny secret like a 6-digit code needs.
- **Advisory lock**: a named lock with no row behind it, held until commit; it makes "count, then
  insert" rules such as the super admin cap safe under concurrency.
- **Check, then consume**: `VerificationCodes.check` counts a wrong guess in its own transaction;
  `consume` uses the code up inside the transaction of the change it authorises, under a row lock,
  so a code is spent if and only if the change commits, and never twice.
