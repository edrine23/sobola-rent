# Security skeleton (M2)

Who may call what. Package `platform.security`. There are no sign-in endpoints yet: those come with
the identity module in M3, which plugs into the pieces below.

## How a request is checked
1. **Public or not.** Endpoints declared in a `PublicEndpoints` bean are open. Everything else
   needs a valid access token in `Authorization: Bearer <token>`.
2. **The token.** A JWT signed with HS256. It is refused (401 `UNAUTHENTICATED`) when:
   - it is missing, malformed, or its signature is wrong;
   - it has expired (15 minutes after it was issued, with 30 seconds of tolerance for clock drift);
   - its issuer is not `sobola-rent`, or it lacks a user id, token id, issue or expiry time.
3. **The account.** The token names a user id only. The user's current state comes from
   `AuthenticatedUserLoader` (implemented by identity in M3), cached for 60 seconds. The token is
   refused (401) when the account does not exist, is not active (suspended, deactivated), or the
   token was issued before the account's cut-off (`tokensValidAfter`: "log out everywhere",
   password change).
4. **The permission.** Every endpoint of ours carries `@PreAuthorize("hasAuthority('resource:action')")`.
   Missing permission: 403 `FORBIDDEN`.
5. **Forced password change.** While `mustChangePassword` is set, every endpoint answers 403
   `PASSWORD_CHANGE_REQUIRED`, except the public ones and those a module lists in a
   `PasswordChangeExemptions` bean (identity: `GET /me`, `POST /me/password`, sessions).
6. **Whom (staff actions).** Use cases call `StaffHierarchy` with levels read fresh from the
   database: staff act only on accounts strictly below their own level (403
   `TARGET_NOT_BELOW_YOUR_LEVEL`), never on themselves (403 `CANNOT_ACT_ON_OWN_ACCOUNT`). Level 0 is
   the super admin; a lower number is more power. Exception, for staff management only: a super
   admin may manage another super admin, so a departed one can always be removed.

All refusals use the usual problem format (`code`, `traceId`). A 401 also carries
`WWW-Authenticate: Bearer`; the client's correct reaction is to refresh once, then sign in again.

## Deny by default, checked at start-up
`EndpointSecurityVerifier` reads every controller in `com.sobolarent` when the app starts and
**refuses to start** if an endpoint:
- has no `@PreAuthorize` and is not fully covered by a `PublicEndpoints` declaration;
- uses `hasRole`, `hasAnyRole` or `permitAll` (check permissions; declare public endpoints instead);
- names a permission that is not in `Permissions.java`, or names it other than as a quoted literal.

## Permissions
`Permissions.java` is the one list of codes, format `resource:action`. M2 has `settings:read`,
`settings:manage` and `audit:read`. Each milestone adds its own. Roles (M3) are database rows that
bundle these codes; authorization checks permissions, never roles.

## Tokens and key rotation
`AccessTokenIssuer.issue(userId)` signs a token with the active key; its header names the key
(`kid`). Settings, `app.security.jwt`:

| Setting | Default | Notes |
|---|---|---|
| `issuer` | `sobola-rent` | |
| `access-token-ttl` | 15m | 1 minute to 1 hour |
| `active-key-id` | `JWT_ACTIVE_KEY_ID`, default `k1` | the key that signs |
| `keys[]` | `k1` = `JWT_SECRET` | every key that may still check a token; each at least 32 bytes |
| `app.security.user-cache-ttl` | 60s | how long a suspension may take to apply; 1 second to 5 minutes |

To rotate: add the new key, switch `active-key-id` to it, and remove the old key once one token
lifetime (15 minutes) has passed. Nobody is signed out. A short secret, a duplicate id or an
unknown active id stops the app at start-up.

## For module authors
- Who is calling: inject `CurrentUser` (`require()`, `find()`, `actor()` for the audit trail).
  Never read `SecurityContextHolder` yourself.
- After changing anything the snapshot holds (status, roles, permissions, password, cut-off), call
  `AuthenticatedUserCache.evictAfterCommit(userId)`.
- The user cache is in this server's memory (Caffeine) behind an interface, so a shared cache
  (Redis) can replace it when the app runs on more than one server.

## Other rules
- Stateless: no server session and no login cookie, so CSRF protection is off. The web
  refresh-token cookie (M3) gets its own Origin check.
- Actuator has its own chain: health and info are open, every other actuator endpoint is refused.
  In production actuator runs on the internal port 8081.
- Responses carry `X-Frame-Options: DENY` and `Referrer-Policy: no-referrer`.

## Postman
Covered in `M03` (it needs sign-in). Tests: `JwtConfigTest`, `SecurityRulesTest`,
`EndpointSecurityVerifierTest`, `SecurityIntegrationTest`.
