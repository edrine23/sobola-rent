# Legal (M8)

Versioned Terms of Service, Privacy Notice, Landlord Agreement and Subscription Terms, a record of
who accepted which exact text, and marketing consents. Module `com.sobolarent.legal` (depends on
`identity` and `notifications`). Migration `V016__legal_documents_and_consents.sql`. Decision:
[ADR 0005](../decisions/0005-sign-up-terms-port.md) (how sign-up records the terms without a cycle).

## For client developers

**Sign-up** needs the versions the person was shown:

1. `GET /api/v1/legal/terms-of-service/current` and `GET /api/v1/legal/privacy-notice/current`
   (public). Show `title` and `body` (Markdown).
2. `POST /api/v1/auth/register` with `"termsVersion": <version>, "privacyVersion": <version>`
   besides the usual fields.
   - 409 `LEGAL_VERSION_OUTDATED`: a newer version came out meanwhile. Reload, show it, send again.
   - 503 `LEGAL_TERMS_UNAVAILABLE`: nothing is published yet (production before launch).

**After a material change takes effect**, every API call answers 403 `TERMS_ACCEPTANCE_REQUIRED`
until the member accepts. These still work: `GET /me`, `POST /me/password`, `/me/legal`,
`/me/consents`, and every public endpoint (sign-in, refresh, sign-out, the documents). Then:

1. `GET /api/v1/me/legal`: each entry of `documents[]` has `acceptedVersion`, `currentVersion`,
   `required` (true = the API is closed until accepted) and `upcoming` (announced, not in force).
2. Show the text and `POST /api/v1/me/legal/acceptances {"type":"TERMS_OF_SERVICE","version":3}`.
   An announced version can be accepted early, which avoids the 403 altogether.

**Marketing consents**: `GET /api/v1/me/consents` gives `{"marketingEmail":false,"marketingSms":false}`;
`PUT` only the fields to change. Both are off until turned on.

## Endpoints

| Endpoint | Who | Notes |
|---|---|---|
| `GET /api/v1/legal/{slug}/current` | public | in force, with `upcoming`; cached 5 min |
| `GET /api/v1/legal/{slug}/versions` | public | history without text, newest first; cached 5 min |
| `GET /api/v1/legal/{slug}/versions/{n}` | public | one version; cached 1 day (never changes) |
| `GET /api/v1/me/legal` | signed in | always reachable |
| `POST /api/v1/me/legal/acceptances` `{"type","version"}` | signed in | always reachable; safe to repeat |
| `GET` · `PUT /api/v1/me/consents` | signed in | always reachable |
| `GET` · `PUT` · `DELETE /api/v1/admin/legal/{slug}/draft` | `legal:manage` | one draft per document; save and discard audited |
| `POST /api/v1/admin/legal/{slug}/draft/publish` `{"material"?,"effectiveAt"?}` | `legal:manage` | 201, the next version; audited `legal.published` with the hash |
| `GET /api/v1/admin/users/{id}/legal` | `user:read` | acceptances and consents; audited `legal.records_viewed` |

Slugs: `terms-of-service`, `privacy-notice`, `landlord-agreement`, `subscription-terms`.
`legal:manage`: SUPER_ADMIN and PLATFORM_ADMIN. `user:read`: as in M5.

| Error | When |
|---|---|
| 404 `LEGAL_DOCUMENT_NOT_FOUND` | unknown slug, or no such published version |
| 404 `LEGAL_DRAFT_NOT_FOUND` | no draft to show, discard or publish |
| 404 `USER_NOT_FOUND` | the staff view of an unknown account |
| 403 `TERMS_ACCEPTANCE_REQUIRED` | the gate (above) |
| 403 `LEGAL_ACCEPTANCE_REQUIRED` | another module's action needs a document accepted first |
| 409 `LEGAL_VERSION_OUTDATED` | sign-up with a version not in force; accepting an unknown or older version |
| 422 `LEGAL_EFFECTIVE_DATE_TOO_SOON` | a material change inside the notice period |
| 422 `LEGAL_EFFECTIVE_DATE_IN_PAST` | a date in the past |
| 503 `LEGAL_TERMS_UNAVAILABLE` | sign-up while no Terms of Service or Privacy Notice is in force |

## Rules

- **Published text never changes.** A database trigger refuses any change to a published version's
  text, dates or flags, and any delete; only the notice bookkeeping may move. A new wording is a new
  version. Drafts are edited freely and discarding one really deletes it.
- **What an acceptance proves**: user, document, version, the SHA-256 of title + blank line + body,
  when, source (`SIGNUP`, `PROMPT`, `APPLICATION`), IP, user agent, platform. Acceptances and
  consents are append-only: a trigger blocks UPDATE, DELETE and TRUNCATE, and the app role may not
  even try.
- **Material and minor changes.** Version 1 is always material. A minor change asks nobody again
  and may take effect at once. A material change takes effect no sooner than
  `LEGAL_MATERIAL_NOTICE_DAYS` (14) after publishing (the default date when none is given).
- **Notices**: a job every minute (ShedLock) emails every active member about an announced material
  change, 200 per transaction, with a resumable cursor; staff are not members and get none.
- **The gate**: once a material version is in force, a member who has not accepted it (or a newer
  one) gets 403 `TERMS_ACCEPTANCE_REQUIRED` outside the exemptions above. Answers are cached 30 s
  per member, so a change reaches everyone within 30 s; accepting clears the member's entry once
  committed. Staff are never stopped.
- **Accepted** means: accepted the newest material version in force, or a newer one. Only the
  Terms of Service and the Privacy Notice are for every member; the Landlord Agreement (M12) and
  Subscription Terms (M10) are accepted when used, through `LegalApi`.
- **Consents**: off until turned on; only a real change is recorded, so the history reads as a list
  of decisions.
- **No terms, no sign-up**: dev and test publish placeholder version 1 of each document at start-up
  (`app.legal.seed-placeholders`). Production seeds nothing, refuses sign-up with 503, and logs a
  warning at every start until staff publish counsel's text.

## For feature developers

```java
legalApi.record(userId, LegalDocumentType.LANDLORD_AGREEMENT, version); // in your transaction; safe to repeat
legalApi.requireAccepted(userId, LegalDocumentType.LANDLORD_AGREEMENT); // 403 LEGAL_ACCEPTANCE_REQUIRED
legalApi.mayEmail(userId);                                              // before any marketing email
```

Service messages (codes, decisions, receipts) need no consent: they are part of the contract.

## Settings and configuration

| Key | Default | Range |
|---|---|---|
| `LEGAL_MATERIAL_NOTICE_DAYS` (runtime) | 14 | 0–90 |
| `app.legal.seed-placeholders` | false (dev and test: true) | |
| `app.legal.jobs.notice-cron` | every minute at :15 (`-` in tests) | |

## Data model (`V016`)

- `legal_document`: one row per version; a draft has no number. Partial unique indexes: one
  number per document and locale, one draft per document and locale. The `locale` column (`en`) is
  ready for Luganda and Swahili. Immutability trigger.
- `legal_acceptance` (one row per person and version) and `consent_record` (the latest row per type
  is the choice): append-only.
- Permission `legal:manage` for SUPER_ADMIN and PLATFORM_ADMIN.

## Code map

| Where | What |
|---|---|
| `legal/LegalApi`, `LegalDocumentType` | what other modules use |
| `identity/SignUpTerms` | identity's port; `legal/application/SignUpTermsAcceptance` implements it |
| `legal/application/ViewLegalDocument` | the public documents |
| `legal/application/EditLegalDraft`, `PublishLegalDocument` | staff drafting and publishing |
| `legal/application/ViewMyLegalStatus`, `AcceptLegalDocument`, `ChangeMarketingConsents` | the member side |
| `legal/application/Acceptances`, `PendingAcceptances`, `PublishedVersions` | the shared rules and the gate's cache |
| `legal/web/TermsAcceptanceGate` | the 403 for pending terms |
| `legal/application/SendLegalChangeNotices`, `config/LegalJobs` | the notice job |
| `legal/application/SeedPlaceholderDocuments` | dev and test placeholders |
| `legal/persistence/LegalRecordStore` | the append-only tables (JdbcClient) |

## Differences from the old implementation

- Identity records the sign-up acceptance through its own `SignUpTerms` port instead of calling
  legal (ADR 0005); legal lists members through `IdentityApi.activeMembersAfter`.
- Tables are singular (`legal_document`, `legal_acceptance`, `consent_record`); `legal_document` has
  no `deleted_at`, `created_by` or `updated_by`; the append-only tables also get the
  `reject_modification()` trigger, not only the REVOKE.
- `SUBSCRIPTION_TERMS` is in the table's type check from the start.
- Saving and discarding a draft are audited (`legal.draft_saved`, `legal.draft_discarded`).
- The gate's exemptions follow the new password gate (`GET /me`, `POST /me/password`, public
  endpoints): the session list is not exempt.
- The notice email text lives in `messages.properties` (`notification.legal.material_change.*`).

## Before launch

- Counsel provides the four documents; staff publish them (production refuses sign-up until the
  Terms of Service and Privacy Notice are published).
- Register with the Personal Data Protection Office (DPPA 2019).
- Luganda and Swahili versions later: the `locale` column is ready.
