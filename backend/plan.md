# Sobola Rent backend: plan

The roadmap for the backend. **Read it before starting work and update it when work moves.**
How to build (structure, conventions, Definition of Done) is in [`CLAUDE.md`](CLAUDE.md). Feature
specs are in `docs/features/`, runbooks in `docs/runbooks/`, and decisions in `docs/decisions/`.

Old implementation, kept for reference and porting only: `E:\projects\sobola-rent-backend`.
Below, `OLD:` means a path in that repo, relative to
`src/main/java/com/idipoedrine/sobola_rent_backend/` unless stated otherwise.

---

## 1. Product

**Sobola Rent** is a rental-management and marketplace platform for Uganda.

| Actor | How they get there | What they do |
|---|---|---|
| Visitor | none | browse published listings, read plans and legal documents |
| Member | signs up (email or `+256` phone) | profile, verify contacts and national ID, become a tenant, apply to be a landlord |
| Landlord | an approved member with an ACTIVE or GRACE subscription | properties, blocks and units, listings, tenancies, rent records, maintenance |
| Tenant | a member linked to a unit through a tenancy (not a role) | sees their tenancy, rent records and receipts, raises maintenance requests |
| Staff | invited `@sobolarent.com` accounts with ranked roles | verification reviews, support, finance, plans, legal, landlord approvals |

**Staff roles** (a lower number means more power; staff act only on roles strictly below their own):

| Role | Level |
|---|---|
| SUPER_ADMIN | 0 (at most 2) |
| PLATFORM_ADMIN | 10 |
| SUPPORT_ADMIN | 20 |
| FINANCE_ADMIN | 20 |
| VERIFICATION_OFFICER | 20 |
| CASE_OFFICER | 30 |

Permissions are `resource:action` codes.

**Non-negotiables:**
- **P1:** Sobola never holds rent.
- Data protection follows the DPPA 2019: NINs and ID images are encrypted, and sensitive reads are audited.
- Production refuses to start with any dev-only adapter.

## 2. Architecture (summary)
Spring Modulith modular monolith (`com.sobolarent`). Modules:
- `platform`: shared, OPEN
- feature modules: `identity`, `notifications`, `files`, `verification`, `legal`, `payments`,
  `subscriptions`, `landlords`, `properties`, `listings`, `tenancy`, `rent`, `maintenance`

Each module exposes only its base package (`<Module>Api`, events, public types). Modules talk
through events where possible. PostgreSQL 18 holds one schema, with migrator and app roles kept
apart. The system runs as one container behind Caddy on EC2 `af-south-1`.

```
platform ◄── every module
notifications ◄── identity, verification, legal, tenancy, subscriptions, … (they call NotificationsApi; ADR 0002)
identity ◄── verification, legal (implements identity's SignUpTerms; ADR 0005), payments, subscriptions, landlords, …
files ◄── identity (profile photo), verification, landlords, listings, maintenance (files → platform only; ADR 0003)
payments ◄── subscriptions, rent
subscriptions ◄── landlords, properties, listings
properties ◄── listings, tenancy, maintenance
tenancy ◄── rent, maintenance
```

## 3. Milestones

Status: ⬜ not started · 🟨 in progress · ✅ done

| # | Milestone | Module(s) | Status | Postman |
|---|---|---|---|---|
| M0 | Repository, tooling and CI | all | ✅ | `M00-platform` |
| M1 | Platform foundation | platform | ✅ | `M01-platform` |
| M2 | Security skeleton | platform.security | ✅ | (in `M03`) |
| M3 | Identity A: accounts and sessions | identity | ✅ | `M03-identity` |
| M4 | Notifications | notifications | ✅ | `M04-notifications` |
| M5 | Identity B: verification, recovery, staff | identity | ✅ | `M05-identity-staff` |
| M6 | Files | files | ✅ | `M06-files` |
| M7 | Identity verification (NIN / KYC) | verification | ✅ | `M07-verification` |
| M8 | Legal | legal | ✅ | `M08-legal` |
| M9 | Payments core | payments | ⬜ | `M09-payments` |
| M10 | Subscriptions | subscriptions | ⬜ | `M10-subscriptions` |
| M11 | Staff 2FA and production deploy | identity, ops | ⬜ | `M11-staff-2fa` |
| M12 | Landlord application | landlords | ⬜ | `M12-landlords` |
| M13 | Properties, blocks and units | properties | ⬜ | `M13-properties` |
| M14 | Listings and marketplace | listings | ⬜ | `M14-listings` |
| M15 | Tenancy | tenancy | ⬜ | `M15-tenancy` |
| M16 | Rent collection and real payment provider | rent, payments | ⬜ | `M16-rent` |
| M17 | Maintenance requests | maintenance | ⬜ | `M17-maintenance` |
| M18 | In-app notifications and preferences | notifications | ⬜ | `M18-inbox` |

M0–M10 port the old slices into the new structure (port and refactor; do not copy and paste). M11 is the
production gate. M12–M18 are new features.

Every milestone also needs the **Definition of Done** from `CLAUDE.md`: tests green, a feature doc,
a Postman collection, and this file updated. Large milestones may ship as several PRs
(`feat(identity): … (M3 1/2)`).

---

### M0: Repository, tooling and CI ✅
**Goal:** an empty but production-shaped project, with CI green from the first commit.
- [x] Git repository at `sobola-rent/` (monorepo root); backend in `backend/`; `.github/` at root
- [x] Base package `com.sobolarent`, `SobolaRentApplication` with `@Modulithic(sharedModules="platform")`
- [x] pom: Modulith 2.2, actuator, springdoc, validation, Testcontainers, ArchUnit, Spotless, JaCoCo
- [x] `ModularityTest`, `ApplicationArchitectureTest`, `AbstractIntegrationTest`, `ApplicationIntegrationTest`
- [x] Config: `application.yaml`, plus `-dev`, `-prod` and `-test` profiles (DB roles, schema `sobola_rent`)
- [x] Ported: `Dockerfile`, `docker-compose.yml`, `.env.example`, `deploy/**`, `docs/runbooks/**`, old `docs/features/**` (as specs)
- [x] Workflows: `backend-ci.yml`, `backend-deploy.yml` (manual), `codeql.yml`, `pr-checks.yml`, `dependabot.yml`, PR template
- [x] Postman: environment, `validate.mjs`, `M00-platform` collection, agent skill
- [x] `CLAUDE.md` and `plan.md`
- [x] User reviews `CLAUDE.md`; first commit; push `main`; create `dev`
- [x] GitHub settings: branch protection on `main` and `dev` (require CI, PR checks and CodeQL), squash-only merges, a `production` environment with a required reviewer
- [x] First green CI run (2026-12-11; the Testcontainers test also passed locally with Docker on 2026-12-12)

### M1: Platform foundation ✅
**Goal:** the shared building blocks every module uses.
**OLD:** `infrastructure/{error,web,time,support,audit,settings,validation,persistence,idempotency,ratelimit,scheduling}`, `V1__bootstrap.sql`, `V2__settings.sql`, `V3__audit_log.sql`
- [x] `platform.error`:
  - `ApiException` hierarchy, `ErrorCode` and `CommonErrorCode`
  - `GlobalExceptionHandler` returning RFC 9457 `ProblemDetail` with `code` and `traceId`
  - SQLSTATE 23505/23503 mapped to 409 `DATA_CONFLICT`
- [x] `platform.web`: `RequestIdFilter`, `PageResponse`, CORS properties
- [x] `platform.time`: `BusinessClock` (Africa/Kampala), testable `MutableClock` for tests
- [x] `platform.support`: `UuidV7`, `TokenHasher`, `AesGcmCipher`, `SequenceGenerator`, `AdvisoryLocks`
- [x] `platform.audit`: `AuditTrail` (MANDATORY transaction, redaction), append-only trigger
- [x] `platform.settings`: typed `SettingDefinition`s with DB overrides, Caffeine cache
- [x] `platform.validation`: `@ValidUgandaPhone`, `@ValidNin` (the NIN rule is provisional), `@StrongPassword`, `@MinimumAge`, `common-passwords.txt`
- [x] `platform.idempotency`: `Idempotency-Key` store (24 h), `JdbcClient`
- [x] `platform.ratelimit`: bucket4j filter. `platform.scheduling`: ShedLock config
- [x] Modulith event publication registry (JDBC) and its migration; `PlatformJobs` retries incomplete publications
- [x] Message bundles: `messages.properties` (English, the default for every language) wired through `MessageSource`; validation messages use it
- [x] Migrations:
  - [x] `V001__platform_bootstrap.sql`: app role locked out of Flyway history; `set_updated_at()` and `reject_modification()` trigger functions (no extensions: none needed yet)
  - [x] `V002__platform_settings.sql`
  - [x] `V003__platform_audit_log.sql`
  - [x] `V004__platform_idempotency.sql`
  - [x] `V005__platform_event_publication.sql`
  - [x] `V006__platform_shedlock.sql`
- [x] Tests:
  - [x] error contract (each exception maps to the right status, code and traceId)
  - [x] UUIDv7 ordering
  - [x] settings override
  - [x] audit is append-only
  - [x] idempotent replay
- [x] **Postman `M01-platform`:** health, liveness, readiness, the `X-Request-Id` echo, and the problem shape for 401 and 405. (A 404 cannot be reached until M2 opens public paths; `ErrorContractTest` covers it.)

### M2: Security skeleton ✅
**Goal:** stateless JWT resource server and the permission model, before any real endpoint exists.
**OLD:** `infrastructure/security/*`, README-SLICE3 in the old repo root
- [x] JWT HS256 with `kid` key rotation (`app.security.jwt.keys[]`). Access TTL 15 min. Issuer `sobola-rent`
- [x] `AuthenticatedUser` and `CurrentUser`; user cache (60 s); `JwtToAuthenticatedUserConverter`
- [x] `Permissions` (`resource:action` codes), `PublicEndpoints` beans per module, and `EndpointSecurityVerifier` (startup fails if an endpoint has neither)
- [x] Staff hierarchy check helper (act only strictly below your own level, never on yourself)
- [x] `PasswordChangeGate` (forced password change), `ProblemDetailSecurityHandlers` (401/403 as ProblemDetail)
- [x] Replace the M0 placeholder `SecurityConfig`
- [x] Tests: missing or invalid or expired token gives 401 `UNAUTHENTICATED`; a missing permission gives 403; the verifier fails on an unannotated endpoint
- **Postman:** covered in `M03` (needs login)

### M3: Identity A: accounts and sessions ✅
**Goal:** members can sign up, sign in and manage their sessions. Old slices 2a and 2b, plus the `MEMBER`/Sobola ID change.
**OLD:** `feature/identity/**` (`RegisterUser`, `LoginUser`, refresh token families, `LoginThrottle`), `V4`–`V6`, `docs/features/identity.md`
- Endpoints:
  - `POST /auth/register`
  - `POST /auth/login`
  - `POST /auth/refresh`
  - `POST /auth/logout`
  - `GET /me`
  - `GET /me/sessions`
  - `DELETE /me/sessions`
  - `DELETE /me/sessions/{id}`
  - `POST /me/password`
- Rules:
  - Sign-in with email or a `+256` phone.
  - Everyone signs up as MEMBER and gets a random Sobola ID (`SBL-XXXX-XXXX`, with a check character).
  - Refresh tokens rotate, with families and a 30 s reuse window; reuse after that revokes the family.
  - At most 10 sessions per user.
  - Lockout after 5 failures in 15 min, with a doubling lock; per-IP rate limits.
  - Passwords follow the policy and the common-password list.
- [x] Domain, use cases and web; migrations `V007__identity_accounts`, `V008__identity_protection`
- [x] Bootstrap super admin (forced password change)
- [x] Integration tests, ported from the old `Identity*IntegrationTest`
- [x] Postman `M03-identity`
- **Postman `M03-identity`:** Auth (register, login member, login staff, refresh, logout), Me, error cases (401, 409 duplicate, 422 weak password, 429 lockout), Sessions

### M4: Notifications ✅
**Goal:** reliable email and SMS. This is now a module, not infrastructure.
**OLD:** `infrastructure/notification/**` (`OutboxStore`, `OutboxDispatcher`, `OutboxJobs`, `Notifications`, `MessageLog`), `V9__notifications.sql`, `docs/features/notifications.md`
- Endpoints: `GET /admin/users/{id}/messages`
- Rules:
  - A transactional outbox: a message exists only if the business change committed.
  - At-least-once delivery with 2-min leases.
  - CRITICAL messages go before NORMAL. Every message expires (3 days at most). Up to 8 retries.
  - Daily SMS cap of 2,000, which CRITICAL messages bypass.
  - Payloads are encrypted with AES-GCM. History is kept 90 days.
- [x] `NotificationsApi.send(...)`, called by other modules inside their transaction (no event listener: ADR 0002). Templates come from `messages.properties` (`notification.<type>.*`)
- [x] Senders: SMTP (SES in prod, Mailpit in dev), Africa's Talking, and LOG (dev/test only; refuses to start in prod)
- [x] Migration `V009__notifications_outbox`; permission `notification:read`; staff hierarchy and audit on the admin view
- [x] Tests: outbox integration (commit/rollback, encryption, retries, expiry, priority, lease, two workers, SMS cap), Mailpit SMTP adapter, Africa's Talking stand-in, admin endpoint (200, 400, 401, 403, hierarchy, 404)
- [x] **Postman `M04-notifications`:** admin message log for a user, and a 403 for a member

### M5: Identity B: verification, recovery and staff ✅
**Goal:** old slices 2c and 2d.
**OLD:** `feature/identity/**`, `V7__identity_recovery.sql`, `V8__identity_staff.sql`
- Endpoints:
  - `POST /me/verification/{email|phone}` and `/confirm`
  - `POST /auth/password/forgot`
  - `POST /auth/password/reset`
  - `POST /me/{email|phone}` and `/confirm` (contact change)
  - `POST /auth/staff-invitation/accept`
  - `POST /admin/staff`, `GET /admin/staff`
  - `POST /admin/staff/{id}/invitation`
  - `PUT /admin/staff/{id}/roles`
  - `POST /admin/staff/{id}/deactivate`
  - `GET /admin/users/{id}`
  - `POST /admin/users/lookup`
  - `POST /admin/users/{id}/{suspend|reactivate|release-phone}`
  - `DELETE /admin/users/{id}/sessions`
- Rules:
  - 6-digit codes, stored as HMACs, valid 15 min, 5 tries.
  - Staff invitation links last 72 h.
  - At most 2 super admins.
  - The hierarchy is enforced on every staff action, and every staff action is audited.
- **Postman `M05-identity-staff`:** Me/verification, password recovery (the code is read from Mailpit or the log in dev), Admin/staff, Admin/users, and 403 hierarchy cases

Part A (codes, verification, recovery, contact change):
- [x] `POST /me/verification/{email|phone}` and `/confirm`; sign-up sends the first two codes
- [x] `POST /auth/password/forgot` (always 202) and `/reset` (ends every session, warns the other channel, lifts the lockout)
- [x] `POST /me/{email|phone}` and `/confirm` (code to the new value; old value told; new session)
- [x] Migration `V010__identity_verification_codes`: HMAC-only codes, 15 min, 5 tries, one live per purpose; send limits (60 s, 5 an hour, 10 SMS a day per number); per-IP limits on forgot/reset
- [x] Tests: verification, recovery and contact-change integration tests; code domain unit test
- [x] Postman `M05-identity-staff` part A (email codes read from Mailpit; SMS confirms need `smsCode`)

Part B (staff and admin actions on users):
- [x] `POST|GET /admin/staff`, invitation resend and accept, roles, deactivate; at most 2 super admins (advisory lock)
- [x] `GET /admin/users/{id}`, lookup, suspend, reactivate, release phone, end sessions; reason audited on every action
- [x] Migration `V011__identity_staff`: `staff_invitation`, eight permissions and the approved role grants
- [x] Tests: staff, account actions and super admin cap integration tests (hierarchy, 401/403, each rule)
- [x] Postman part B with 403 hierarchy cases

### M6: Files ✅
**OLD:** `feature/files/**`, `infrastructure/{storage,antivirus,media}`, `V10__files.sql`, `docs/features/files.md`, `docs/runbooks/files-s3.md`
- Endpoints:
  - `POST /files`
  - `GET /files/{id}`
  - `DELETE /files/{id}`
  - `GET /files/{id}/content` (signed link, public)
  - `PUT /me/photo`, `DELETE /me/photo`
- Rules:
  - The type is judged from the bytes. ClamAV scans every upload. Images are re-encoded with metadata and GPS stripped.
  - KYC and landlord documents are sealed (encrypted).
  - Signed links last 5 min.
  - Unattached uploads are deleted after 24 h.
  - Per user: 30 uploads per hour and 200 MB.
  - Other modules grant access by implementing `FileAccessPolicy` (deny by default).
- [x] Storage: LOCAL (dev/test) and S3. Scanners: DEV (EICAR only) and CLAMAV
- [x] Endpoints and rules above; profile photo in identity through `FilesApi`; `GET /me` shows `photo`
- [x] Migrations `V012__files_storage` (`stored_file`, `file:read-sensitive` for SUPER_ADMIN and VERIFICATION_OFFICER) and `V013__identity_profile_photo`
- [x] Tests: files integration (each rule, 401/404), crypto, ClamAV protocol, images, LOCAL and S3 stores
- [x] Postman `M06-files`
- **Postman `M06-files`:** upload (form-data), metadata, signed content link, profile photo, rejection cases (bad type, EICAR, quota)

### M7: Identity verification (NIN / KYC) ✅
**OLD:** `feature/verification/**`, `V11__identity_verification.sql`, `docs/features/verification.md`
- Endpoints:
  - `GET /me/identity-verification`, `POST /me/identity-verification`
  - Under `/admin/identity-verifications`:
    - `GET /summary`
    - `GET /`
    - `GET /{id}`
    - `POST /next`
    - `POST /{id}/claim`, `DELETE /{id}/claim`
    - `POST /{id}/{approve|reject|revoke|nin}`
- Rules:
  - Requires a verified email and phone.
  - The member uploads the card front, the back and a selfie. They must be 18 or older. At most 5 submissions in 30 days.
  - Staff claims last 30 min, and staff never review their own submission.
  - A NIN already verified elsewhere is flagged through a blind index and blocks approval.
  - Approval replaces the account's names with the ones on the card.
  - Retention: 90 days after a rejection, 730 days after a revocation.
- [x] Endpoints and rules above in module `verification` (depends on identity, files, notifications); `IdentityApi` (new) records the verified names; `VerificationApi` for later modules; `KycFileAccessPolicy` lets the claim holder open the photos
- [x] The 9-digit card number is collected and sealed; an `IdentityChecker` seam runs an automated check in a background job, with separate data and face results; only `ManualReviewOnly` ships (ADR 0004)
- [x] Migrations `V014__identity_verified_identity` and `V015__verification_identity_checks` (`identity_verification`; `verification:review`, `verification:revoke`, `nin:read-full`)
- [x] Tests: verification integration (each rule, 401/403/404, claims, duplicates, reveal, revoke, files access), check job integration, domain and NIN sealing unit tests
- [x] Postman `M07-verification`
- **Postman `M07-verification`:** member submits (using M6 file ids), officer queue, claim, approve or reject, NIN reveal (audited)

### M8: Legal ✅
**OLD:** `feature/legal/**`, `V12__legal_consent.sql`, `docs/features/legal.md`
- Endpoints:
  - `GET /legal/{slug}/current`
  - `GET /legal/{slug}/versions`, `GET /legal/{slug}/versions/{n}`
  - `GET /me/legal`
  - `POST /me/legal/acceptances`
  - `GET /me/consents`, `PUT /me/consents`
  - `GET /admin/legal/{slug}/draft`, `PUT /admin/legal/{slug}/draft`, `DELETE /admin/legal/{slug}/draft`
  - `POST /admin/legal/{slug}/draft/publish`
  - `GET /admin/users/{id}/legal`
- Rules:
  - Published versions cannot be changed (DB trigger). Acceptances and consents are append-only.
  - A material change needs 14 days' notice; after it takes effect members get 403 `TERMS_ACCEPTANCE_REQUIRED`.
  - Marketing consent is off by default.
- [x] **Hook into sign-up:** `POST /auth/register` now requires `termsVersion` and `privacyVersion`; identity calls its own `SignUpTerms` port, which legal implements (ADR 0005)
- [x] Endpoints and rules above in module `legal` (depends on identity, notifications); `LegalApi` for later modules; `IdentityApi.activeMembersAfter` for the notice job; the terms gate (staff never gated, 30 s cache)
- [x] Migration `V016__legal_documents_and_consents` (`legal_document` with the immutability trigger, append-only `legal_acceptance` and `consent_record`, `legal:manage` for SUPER_ADMIN and PLATFORM_ADMIN); four document types, `SUBSCRIPTION_TERMS` included
- [x] Tests: legal integration (reading, sign-up, 503 without terms, evidence immutability, drafting, minor and material changes, the gate, early acceptance, consents, `LegalApi`), domain unit test; identity tests and every Postman sign-up send the versions
- [x] Postman `M08-legal`
- **Postman `M08-legal`:** public docs, admin draft and publish, member acceptance, consents (the gate case needs the 14-day notice to pass, so it is in the integration tests instead)

### M9: Payments core ⬜
**OLD:** `feature/payments/**`, `V13__payments_core.sql`, `docs/features/payments.md`
- Endpoints:
  - `POST /payments/webhooks/{provider}`
  - `GET /me/payments`, `GET /me/payments/{id}`
  - `GET /admin/payments`, `GET /admin/payments/{id}`
- Rules:
  - A `PaymentGateway` port. Only a SIMULATED provider exists, and it refuses to start in prod.
  - An `Idempotency-Key` is required.
  - A signed webhook inbox. A double-entry ledger whose DB rejects unbalanced entries.
  - Pending payments are re-checked after 10 min and expire after 24 h.
  - A mismatched amount or currency gives NEEDS_REVIEW.
  - Modules plug in by implementing `PaymentPurpose`.
- **Postman `M09-payments`:** simulated webhook (with a signature pre-request script), my payments, admin payments

### M10: Subscriptions ⬜
**OLD:** `feature/subscriptions/**`, `V14__subscriptions.sql`, `docs/features/subscriptions.md`
- Endpoints:
  - `GET /plans`, `GET /plans/{code}`
  - `GET /me/subscription`
  - `POST /me/subscription/payments`
  - `POST /me/subscription/change`, `DELETE /me/subscription/change`
  - `POST /me/subscription/cancel`, `DELETE /me/subscription/cancel`
  - `GET /admin/plans`, `POST /admin/plans`
  - `GET /admin/plans/{id}`, `PATCH /admin/plans/{id}`
  - `POST /admin/plans/{id}/versions`
  - `GET /admin/subscriptions`, `GET /admin/subscriptions/{id}`
  - `POST /admin/subscriptions/grants`
- Rules:
  - PENDING_PAYMENT → ACTIVE → GRACE (7 days) → LAPSED, or CANCELLED.
  - Periods are whole Kampala days. Renewal is manual, with reminders 7, 3 and 1 days before.
  - Upgrades are prorated (rounded up). Downgrades apply at the next period and must fit current usage (`LandlordUsage`).
  - A price rise needs 30 days' notice. Staff can grant up to 24 months.
- **Postman `M10-subscriptions`:** plans, checkout and pay (simulated), change and cancel, admin plans, versions and grants

### M11: Staff 2FA and production deploy ⬜
**Goal:** the launch gate for staff accounts (old planned slice 2e), and turning deployment on.
- [ ] Staff TOTP 2FA:
  - enrol, confirm, disable (by a higher rank), recovery codes
  - `POST /auth/login` returns a 2FA challenge for staff
  - `POST /auth/login/2fa`
- [ ] Enable a `workflow_run` trigger in `backend-deploy.yml`; configure secrets and the `production` environment; dry-run `deploy.sh --rollback`
- [ ] Runbooks re-checked against the new image name `ghcr.io/edrine23/sobola-rent/backend`
- **Postman `M11-staff-2fa`**

### M12: Landlord application ⬜ (new)
**Goal:** a member becomes a landlord.
- Flow:
  1. The member applies with business details and LANDLORD_DOCUMENT files.
  2. Staff review: approve or reject, with claims as in M7.
  3. On approval, the member accepts the Landlord Agreement (M8) and is offered a subscription (M10).
  4. LANDLORD is granted on the first ACTIVE subscription (listening to `SubscriptionActivated`).
- Endpoints (draft):
  - `GET /me/landlord-application`, `POST /me/landlord-application`
  - `/admin/landlord-applications`: list, get, claim, approve, reject
- Needs: verified identity (M7), `FileAccessPolicy` for LANDLORD_DOCUMENT
- **Postman `M12-landlords`**

### M13: Properties, blocks and units ⬜ (new)
**Goal:** landlords model their portfolio.
- Entities:
  - Property: name, district, area, GPS (optional), type
  - Block
  - Unit: label, bedrooms, rent amount in UGX, rent period, status VACANT, OCCUPIED or UNAVAILABLE
- Endpoints (draft): `/landlord/properties` CRUD, `/landlord/properties/{id}/blocks` CRUD, `/landlord/blocks/{id}/units` CRUD
- Rules:
  - Implement `LandlordUsage` for subscriptions. Creation is blocked when the plan limit is reached.
  - Read-only while LAPSED.
  - Ownership is checked per property.
- **Postman `M13-properties`**

### M14: Listings and marketplace ⬜ (new)
**Goal:** vacant units are advertised publicly.
- Rules:
  - A landlord publishes a listing for a VACANT unit, with photos (LISTING_PHOTO files become public on publish).
  - Optional staff approval (`/admin/listings/{id}/approve`).
  - A listing is visible only while the landlord's subscription is ACTIVE or GRACE.
- Endpoints (draft):
  - `GET /listings` (filters: district, price range, bedrooms; paged), `GET /listings/{id}`
  - `/landlord/listings` CRUD, plus publish and unpublish
  - `/admin/listings` moderation
- Search: Postgres full-text plus filters. An ADR is needed before adding any search engine.
- **Postman `M14-listings`**

### M15: Tenancy ⬜ (new)
**Goal:** link a member to a unit and track what is owed.
- Rules:
  - The landlord invites a member (by Sobola ID or phone) to a unit. The member accepts.
  - A verified ID is required to accept.
  - Tenancy agreement template and terms: start date, rent, period, deposit.
  - The unit becomes OCCUPIED. Ending the tenancy frees the unit.
- Rent records:
  - the schedule is generated per period (Kampala days)
  - reminders through notifications (`tenancy.rent_reminder`)
  - CASH payments are recorded by the landlord and confirmed by the tenant
- Endpoints (draft):
  - `/landlord/tenancies` (invite, list, end)
  - `/me/tenancies` (accept, view)
  - `/me/tenancies/{id}/rent-records`
  - `/landlord/rent-records/{id}/cash`
  - `/me/rent-records/{id}/confirm`
- **Postman `M15-tenancy`**

### M16: Rent collection and real payment provider ⬜ (new)
**Goal:** tenants pay rent by mobile money without Sobola holding it (**P1**).
- [ ] An ADR choosing the provider (Flutterwave, Pesapal, Yo! Payments, MTN/Airtel direct) and the settlement model, so funds go to the landlord's own account
- [ ] Provider adapter behind `PaymentGateway`; rent implements `PaymentPurpose`
- [ ] Old 7b: refunds needing two people, receipts (EFRIS question pending), finance views, daily settlement report
- [ ] Before real money: WAL archiving and PITR live (see launch gates)
- **Postman `M16-rent`**

### M17: Maintenance requests ⬜ (new)
- Rules:
  - A tenant raises a request (category, description, MAINTENANCE_PHOTO files).
  - The landlord triages: status OPEN → IN_PROGRESS → RESOLVED → CLOSED, with comments.
  - Both parties are notified on changes. The landlord gets file access through `FileAccessPolicy`.
- Endpoints (draft): `/me/maintenance-requests`, `/landlord/maintenance-requests`
- **Postman `M17-maintenance`**

### M18: In-app notifications and preferences ⬜
**Goal:** old planned slice 3b.
- Endpoints: `GET /me/notifications`, mark as read, and `GET|PUT /me/notification-preferences`
- [ ] SES bounce and complaint handling; Africa's Talking delivery reports
- **Postman `M18-inbox`**

---

## 4. Backlog (not scheduled)
- Reservations (unpaid-reservation expiry, `RESERVATION_EXPIRY_DAYS`)
- Cases module (CASE_OFFICER), including the "claim my number now" flow
- Automatic ID checks (Smile ID / NIRA), selfie liveness, refugee ID and passport
- Luganda and Swahili message bundles and legal translations
- Reviews and ratings; landlord–tenant messaging
- Frontend (web) in `sobola-rent/web/`, which reuses the root workflows

## 5. Launch gates (not code, all required before public launch)
- [ ] Counsel's text for the Terms of Service, Privacy Notice, Landlord Agreement and Subscription Terms
- [ ] PDPO registration (DPPA 2019)
- [ ] URA EFRIS question answered by the accountant
- [ ] Continuous WAL archiving and point-in-time recovery (before real money)
- [ ] Domain `sobolarent.com`, SES production access, Africa's Talking sender ID
- [ ] Staff 2FA (M11)

## 6. Changes to this plan
| Date | Change |
|---|---|
| 2026-12-11 | Plan created from the old repo. Notifications (M4) moved ahead of Identity B (M5), because verification codes and password recovery must send messages. |
| 2026-12-12 | M0 done. `dev` is the default branch. Rulesets `protect-main` and `protect-dev` require a PR (squash only), Backend CI, PR checks, Dependency review and CodeQL. Backend CI now runs on every PR and push (no path filter), so the required checks always report. |
| 2026-12-12 | M1 split into three PRs: A (error, web, time, support, V001), B (audit, settings, validation, messages), C (idempotency, rate limit, scheduling, event registry, Postman). Decisions: Ugandan mobile numbers only for now; NIST password rules kept; minimum age 18; idempotency records kept 24 h; audit kept indefinitely; Caffeine for in-memory caching and rate limits, behind interfaces so Redis can replace them when the app runs on more than one server. Security errors raised in filters now use the problem format. |
| 2026-12-12 | M1 part B. Phone rule: only Ugandan mobiles (`07x`); the old rule also allowed `039` fixed lines, which cannot receive SMS, so they were dropped. English text lives in `messages.properties` (the default for every language) instead of `messages_en.properties`, so a missing translation always falls back to English. Settings cache behind `SettingOverrideCache` (Caffeine now, 60-second expiry). |
| 2026-12-12 | M1 done (part C). Module events: finished publications are deleted (`completion-mode: delete`); incomplete ones are retried every 5 minutes after 5 minutes, so listeners must cope with running twice. `idempotency_key.user_id` gets its foreign key in M3, when `users` exists. Rate limiter behind `RateLimiter` (Bucket4j in memory now). |
| 2026-12-12 | M2 done in one PR. HS256 with key rotation, 15-minute access tokens, user snapshot cached 60 s, start-up refusal on an unprotected endpoint. `AuthenticatedUser` carries `staffLevel`; the hierarchy rule is the pure `StaffHierarchy` helper (identity reads levels fresh from the database in M3). The old snapshot's email, phone and identity-verified flags are left for the milestones that need them. Error codes `PASSWORD_CHANGE_REQUIRED`, `CANNOT_ACT_ON_OWN_ACCOUNT` and `TARGET_NOT_BELOW_YOUR_LEVEL` are platform codes. Spec: `docs/features/security.md`. |
| 2026-12-12 | M3 split into two PRs: A (sign-up, sign-in, refresh, sign-out, `/me`, password change, Sobola ID, bootstrap admin, `V007`) and B (lockout, per-IP limits, sessions list, log out everywhere, session cap). Decisions: email and phone both required at sign-up; web refresh token as an HttpOnly cookie now; old lockout and limit numbers kept. **Session lifetimes shortened** (the old 30-day sliding session was too long): members 7 days unused / 30 days at most, staff 12 hours unused / 7 days at most, all runtime settings. Tables use singular names (`user_account`, `credential`, `role`, `refresh_token`); `user` is reserved in Postgres. `PasswordEncoder` lives in identity. `RequestMetadata` (platform.audit) is now public so sessions can record the device. `idempotency_key.user_id` gets its foreign key in M3 B. |
| 2026-12-12 | M3 done with part B (`V008__identity_protection`): wrong-password lockout per typed email/phone (unknown ones lock the same way; also the current-password check of a signed-in user), answered 429 `AUTH_TOO_MANY_ATTEMPTS` with Retry-After (the plan's "423" became 429, one status for every "wait and retry"); per-IP limits on register, login and refresh; `GET/DELETE /me/sessions`; 10-session cap (least recently used is signed out). All limits are runtime settings. `idempotency_key.user_id` now has its foreign key. Tests run with `forward-headers-strategy: native` and give each client its own address, like production behind Caddy. Also fixed in part A: public endpoints ignore a stale `Authorization` header. |
| 2026-12-12 | Swagger: every endpoint is documented (`@Operation`, `@ApiResponse` with error codes, `@Tag`, field examples), with bearer sign-in (Authorize button), the error body and `X-Client-Platform` added for all by `ApiDocsConfig`. Off in production (decided). The build now fails on an undocumented endpoint, and Swagger is part of the Definition of Done in `CLAUDE.md`. |
| 2026-12-29 | M4 done in one PR. **Direction changed:** notifications depends on platform only and other modules call `NotificationsApi.send` in their transaction; no event listener (a cycle with identity, and codes would sit unencrypted in the event table). ADR 0002. Text is rendered from `messages.properties` keys `notification.<type>.sms|email.subject|email.body` when queued. Added `spring-boot-starter-mail`. `notification:read` for SUPER_ADMIN, PLATFORM_ADMIN and SUPPORT_ADMIN; the admin view applies the staff hierarchy (levels via `AuthenticatedUserLoader`) and audits every look (`notification.log_viewed`), unlike the old code. The list is paged (`PageResponse`) instead of the old `?limit=`. Setting renamed `NOTIFICATIONS_SMS_DAILY_CAP`. Table `outbound_message` (singular). `@EnableAsync` is now on in the platform. |
| 2026-12-29 | M5 split into two PRs: A (one-time codes: verification, password recovery, contact change, `V010`) and B (staff and admin actions on users). Part A ports the old rules (6 digits, HMAC under `VERIFICATION_CODE_SECRET`, 15 min, 5 tries, 60 s / 5 an hour / 10 SMS a day per number, silent `forgot`, code checked before anything in `reset`). Differences from the old code: a reset and a confirmed contact change also move the token cut-off, so live access tokens stop at once (the old code only revoked refresh tokens); settings renamed `IDENTITY_CODE_*` and `IDENTITY_PASSWORD_*_PER_IP_PER_HOUR`; templates are `messages.properties` keys. identity now declares `allowedDependencies = "notifications"`. The app refuses to start without a 32-byte `VERIFICATION_CODE_SECRET` (dev has a fallback). |
| 2026-12-29 | M5 done with part B (`V011__identity_staff`). Permissions as approved: SUPER_ADMIN and PLATFORM_ADMIN get all eight (`staff:create`, `staff:manage-roles`, `staff:deactivate`, `user:read`, `user:suspend`, `user:reactivate`, `user:force-logout`, `user:release-phone`); SUPPORT_ADMIN `user:read`, suspend, force-logout and release-phone; FINANCE_ADMIN, VERIFICATION_OFFICER and CASE_OFFICER `user:read`. Differences from the old code: viewing and looking up an account apply the staff hierarchy too (the old code let any `user:read` holder see anyone); suspend, deactivate, release-phone and force-logout also move the token cut-off, so live access tokens stop at once; actor levels are read from the database on every action. The staff list stays visible to every `user:read` holder. Accepting an invitation is limited to 30 an hour per address (new). Audit `user.sessions_revoked` is now `user.sessions_ended`. |
| 2026-12-29 | M6 done (`V012__files_storage`, `V013__identity_profile_photo`). Approved: AWS SDK v2 S3 (Apache 4 client) and TwelveMonkeys JPEG/WebP; `files` depends on `platform` only and `identity` on `files` (ADR 0003, removing the cycle in the diagram); `file:read-sensitive` for SUPER_ADMIN and VERIFICATION_OFFICER. `apache5-client` is excluded from the S3 dependency so Spring's `RestClient` keeps its client (no hidden retries on SMS calls). Differences from the old code: table `stored_file` (was `files`) with `sealed` (was `encrypted`); settings renamed `FILES_*`; the jobs use JPA, not plain SQL, on the same table; an empty upload is 400 (was 422). |
| 2026-12-30 | M7 done in one PR (`V014__identity_verified_identity`, `V015__verification_identity_checks`). Approved: `verification` depends on identity, files and notifications; new public `IdentityApi` (find an account, record or clear a verified identity) and `VerificationApi` (`isVerified`, `verifiedIdentity`); permissions `verification:review` (SUPER_ADMIN, PLATFORM_ADMIN, VERIFICATION_OFFICER), `verification:revoke` (SUPER_ADMIN, PLATFORM_ADMIN), `nin:read-full` (SUPER_ADMIN, VERIFICATION_OFFICER); the NIN rule stays provisional. After reviewing Laboremus Streamline: a person always decides, the 9-digit card number is collected now (sealed, revealed with the NIN), and an automated NIRA check can be added as an `IdentityChecker` adapter run by a background job, with data and face results stored apart; M7 ships only `ManualReviewOnly` (ADR 0004). Differences from the old code: table `identity_verification` (singular) without `deleted_at`; data and face match columns replace `check_result`; settings renamed `VERIFICATION_*` (`KYC_*_DOCUMENT_RETENTION_DAYS` became `VERIFICATION_*_FILES_RETENTION_DAYS`) plus `VERIFICATION_CHECK_MAX_ATTEMPTS`; `AuthenticatedUser` carries no verification flags (verification asks `IdentityApi`, so no cache refresh); `EMAIL_NOT_VERIFIED` and `PHONE_NOT_VERIFIED` are verification error codes; revealing and revoking also refuse your own submission; the reveal returns the card number too and is `no-store`; message text lives in `messages.properties`. |
| 2026-12-30 | M8 done in one PR (`V016__legal_documents_and_consents`). Approved: identity defines `SignUpTerms` and legal implements it, so sign-up records the accepted versions in its transaction without a cycle (ADR 0005); `legal` depends on identity and notifications; `IdentityApi.activeMembersAfter` for the notice job; `LegalApi` (record, hasAccepted, requireAccepted, mayEmail, maySms); the terms gate (403 `TERMS_ACCEPTANCE_REQUIRED`, staff never gated); `legal:manage` for SUPER_ADMIN and PLATFORM_ADMIN; four document types. Breaking: `POST /auth/register` requires `termsVersion` and `privacyVersion` (every Postman sign-up updated). Differences from the old code: singular tables without `deleted_at`; the append-only tables also get the `reject_modification()` trigger; `SUBSCRIPTION_TERMS` in the type check from the start; saving and discarding a draft are audited; the gate's exemptions follow the new password gate (the session list is not exempt); the notice email text lives in `messages.properties`. |
