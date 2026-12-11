# Feature 6: Legal and consent

Versioned Terms of Service, Privacy Notice and Landlord Agreement, a record of who accepted
which exact text, and marketing consents. Package `feature/legal`. Decisions L1–L11
(5 Nov 2026).

| Slice | Branch | Status |
|---|---|---|
| 6a documents, sign-up acceptance, material-change gate and notices, consents (V12) | `feature/legal-consent` | **this PR** |
| Landlord Agreement accepted in the landlord application | with Landlord application | |
| Tenancy agreement templates | with Tenancy | |

## For client developers

**Sign-up** now needs the versions the person was shown:

1. `GET /api/v1/legal/terms-of-service/current` and `/api/v1/legal/privacy-notice/current`
   (public). Show `title` and `body` (Markdown).
2. `POST /api/v1/auth/register` with `"termsVersion": <version>, "privacyVersion": <version>`.
   409 `LEGAL_VERSION_OUTDATED` means a newer version came out meanwhile: reload, show it,
   resubmit. 503 `LEGAL_TERMS_UNAVAILABLE` means nothing is published yet (production before
   launch).

**After a material change takes effect**, every API call answers 403
`TERMS_ACCEPTANCE_REQUIRED` until the member accepts. These still work: `GET /me`,
`/me/legal`, `/me/consents`, password, sessions, logout and every public endpoint. Then:

1. `GET /api/v1/me/legal`: `documents[]` shows `acceptedVersion`, `currentVersion`, `required`,
   and `upcoming` (announced, not in force yet).
2. Show the text and `POST /api/v1/me/legal/acceptances {"type":"TERMS_OF_SERVICE","version":3}`.
   An announced version can be accepted early.

**Marketing consents**: `GET /api/v1/me/consents` → `{"marketingEmail":false,"marketingSms":false}`;
`PUT` the fields to change. Both are off until turned on.

## Endpoints

| Endpoint | Auth | Notes |
|---|---|---|
| `GET /api/v1/legal/{slug}/current` | public | in force + `upcoming`; cached 5 min |
| `GET /api/v1/legal/{slug}/versions` · `/versions/{n}` | public | history · one version (cached 1 day: never changes) |
| `GET /api/v1/me/legal` · `POST /api/v1/me/legal/acceptances` | signed in | always reachable |
| `GET` · `PUT /api/v1/me/consents` | signed in | always reachable |
| `GET` · `PUT` · `DELETE /api/v1/admin/legal/{slug}/draft` | `legal:manage` | one draft per document |
| `POST /api/v1/admin/legal/{slug}/draft/publish` `{"material","effectiveAt"?}` | `legal:manage` | becomes the next version; audited `legal.published` with the hash |
| `GET /api/v1/admin/users/{id}/legal` | `user:read` | acceptances + consents; audited |

Slugs: `terms-of-service`, `privacy-notice`, `landlord-agreement`. `legal:manage` is held by
SUPER_ADMIN and PLATFORM_ADMIN.

## Rules

- **Immutable once published (L2)**: a database trigger refuses any change to a published
  version's text or dates, and any delete. A new wording is a new version.
- **What an acceptance proves (L3)**: user, document, version, the SHA-256 of title + blank
  line + body, when, source (`SIGNUP`, `PROMPT`, `APPLICATION`), IP, user agent, platform. The
  application role cannot UPDATE or DELETE acceptances or consents.
- **Material vs minor (L4)**: version 1 is always material. A minor change asks nobody again.
  A material change must take effect at least `LEGAL_MATERIAL_NOTICE_DAYS` (14) after
  publishing. Every active member gets an email (job every minute, 200 per batch, resumable
  cursor). Once it is in force, the gate applies within 30 seconds. Staff accounts are never
  gated.
- **Accepted** means: accepted the newest material version in force, or a newer one.
- **No terms, no sign-up (L10)**: dev and test seed placeholder version 1 of each document
  (`app.legal.seed-placeholders`). Production seeds nothing, refuses sign-up with 503, and logs
  a warning at every start until staff publish counsel's text.

## For feature developers

```java
legalAcceptances.record(userId, LegalDocumentType.LANDLORD_AGREEMENT, version); // in your transaction
legalAcceptances.requireAccepted(userId, LegalDocumentType.LANDLORD_AGREEMENT); // 403 LEGAL_ACCEPTANCE_REQUIRED
marketingConsents.mayEmail(userId);                                              // before any marketing
```

## Data model (V12)

`legal_documents` (one row per version; a draft has no number; immutability trigger),
`legal_acceptances` and `consent_records` (append-only). Permission `legal:manage`.

## Before launch

- Counsel provides the Terms of Service, Privacy Notice and Landlord Agreement; staff publish them.
- Register with the Personal Data Protection Office (DPPA 2019).
- Luganda and Swahili versions: the `locale` column is ready (L9).
