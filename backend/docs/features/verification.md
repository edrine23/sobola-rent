# Feature 5: Identity verification

A member proves who they are with their national ID; staff review it. Enrollment as a tenant and
landlord applications will require it. Package `feature/verification`. Decisions V1–V12
(5 Nov 2026).

| Slice | Branch | Status |
|---|---|---|
| 5a member submission, staff queue, claims, decisions, revoke, NIN reveal (V11) | `feature/verification-identity` | **this PR** |
| automated check through a vendor (Smile ID or NIRA) behind `IdentityChecker` | later | |

## For client developers: the member flow

1. The member has a **verified email and phone** (otherwise 403 `EMAIL_NOT_VERIFIED` /
   `PHONE_NOT_VERIFIED`).
2. Upload three photos with `POST /api/v1/files`, `purpose=KYC_DOCUMENT`: the card's **front**,
   its **back**, and a **selfie holding the card**.
3. `POST /api/v1/me/identity-verification`:

```json
{ "nin": "CM1234567890AB", "surname": "OKELLO", "givenNames": "Jane Mary",
  "dateOfBirth": "1995-03-14", "frontFileId": "…", "backFileId": "…", "selfieFileId": "…" }
```

4. Show `GET /api/v1/me/identity-verification`: `status` is `NOT_STARTED`, `SUBMITTED`,
   `IN_REVIEW`, `VERIFIED`, `REJECTED` or `REVOKED`. After a rejection, show `rejectionReason`
   and `note`; offer "submit again" only when `canSubmit` is true.
5. `GET /api/v1/me` now has `identityVerified`. Once verified, the names on the account are the
   ones from the card and only support can change them.

| Error | When |
|---|---|
| 409 `VERIFICATION_ALREADY_OPEN` / `IDENTITY_ALREADY_VERIFIED` | one at a time; already done |
| 422 `UNDERAGE` / `DATE_OF_BIRTH_INVALID` | under 18; future or > 120 years |
| 422 `VERIFICATION_BLOCKED` | after a DUPLICATE or SUSPECTED_FRAUD rejection, or a revocation: contact support |
| 422 `VERIFICATION_FILES_NOT_DISTINCT` | the same upload used twice |
| 422 `STAFF_ACCOUNT_NOT_ELIGIBLE` | staff accounts are not verified as members |
| 429 `VERIFICATION_SUBMISSION_LIMIT` | more than 5 submissions in 30 days; see `Retry-After` |
| 403 `IDENTITY_NOT_VERIFIED` | any later action that needs a verified identity |

## Staff endpoints (`/api/v1/admin/identity-verifications`)

| Endpoint | Permission | Notes |
|---|---|---|
| `GET /summary` | `verification:review` | waiting, in review, oldest |
| `GET ?status=&page=&size=&sort=` | `verification:review` | open ones oldest first by default; masked NIN, `possibleDuplicate` |
| `GET /{id}` | `verification:review` | full view, **audited** `verification.viewed` |
| `POST /next` | `verification:review` | the one you hold, else claims the oldest free one; 204 when empty |
| `POST /{id}/claim` · `DELETE /{id}/claim` | `verification:review` | take / renew · give back |
| `POST /{id}/approve` `{"note"?}` | `verification:review` | you must hold the claim |
| `POST /{id}/reject` `{"reason","note"?}` | `verification:review` | note required for `OTHER`; the member reads it |
| `POST /{id}/revoke` `{"reason"}` | `verification:revoke` | VERIFIED only |
| `POST /{id}/nin` `{"reason"}` | `nin:read-full` | the full NIN, **audited** with the reason |

Rejection reasons: `BLURRY_DOCUMENT`, `NAME_MISMATCH`, `DOB_MISMATCH`, `EXPIRED_DOCUMENT`,
`SELFIE_MISMATCH`, `DUPLICATE`, `SUSPECTED_FRAUD`, `OTHER`.

| Role | review | revoke | full NIN | ID photos |
|---|---|---|---|---|
| SUPER_ADMIN | yes | yes | yes | always (`file:read-sensitive`) |
| PLATFORM_ADMIN | yes | yes | no | only while holding the claim |
| VERIFICATION_OFFICER | yes | no | yes | always (`file:read-sensitive`) |

Every staff view of a photo is audited by Files (`file.viewed`).

## Rules

- **Claims (V7)**: one officer per submission. A claim lasts
  `IDENTITY_VERIFICATION_CLAIM_MINUTES` (30) and then anyone may take it over. `next` uses
  `FOR UPDATE SKIP LOCKED`, so two officers asking together get different rows. Nobody reviews
  their own submission (403 `CANNOT_REVIEW_OWN_VERIFICATION`).
- **Duplicates (V4)**: a NIN already verified on another account is accepted, flagged
  (`possibleDuplicate`, `sameNinElsewhere`), and cannot be approved (409
  `NIN_ALREADY_VERIFIED`): reject it as DUPLICATE. A unique index on verified NINs settles races.
- **Approval (V5, V12)**: in one transaction the row becomes VERIFIED, Identity adopts the given
  names and surname as first and last name, sets `users.identity_verified_at` and refreshes the
  cached snapshot after commit. Email and SMS go to the member (V11).
- **Revocation**: clears the account's verified status at once; a new submission needs support.
- **Retention (V10, settings)**: photos of a verified identity are kept;
  `KYC_REJECTED_DOCUMENT_RETENTION_DAYS` (90) after a rejection, `KYC_REVOKED_DOCUMENT_RETENTION_DAYS`
  (730) after a revocation. Deleting a verified member's photos 2 years after account closure
  comes with member account closure. Counsel to confirm the numbers before launch.

## Concepts

- **Blind index**: an encrypted value can't carry a unique index, because the same NIN
  encrypts differently every time. We also store `HMAC(key, NIN)`, which is always the same for
  the same NIN, so the database can enforce uniqueness and find duplicates. Without the key, the
  hash can't be turned back into the NIN. A plain SHA-256 would not be enough: there are few
  enough possible NINs to try them all.
- **Claim with a lease**: a claim is a row lock that people can see and that runs out on its
  own. It stops duplicate or contradictory reviews, and a closed laptop can't block an item.

## For feature developers

```java
currentUser.requireVerifiedIdentity();                 // the signed-in member (403 IDENTITY_NOT_VERIFIED)
identityVerificationQuery.isVerified(otherUserId);     // someone else, e.g. a tenant being enrolled
identityVerificationQuery.verifiedIdentity(otherUserId); // legal names + date of birth, never the NIN
```

## Data model (V11)

`identity_verifications`: one row per submission. `nin_encrypted` (AES-GCM bound to the
member's id), `nin_hash` (HMAC, hex), `nin_masked`, names and date of birth as on the card, the
three file ids, `status`, `check_result` (`NOT_CHECKED` until a vendor is added),
`duplicate_of_user_id`, claim, decision and revocation columns. Partial unique indexes: one
VERIFIED row per NIN, one open and one VERIFIED row per member. `users.identity_verified_at` is
new.

## Configuration

`NIN_ENCRYPTION_KEY` (32 random bytes, Base64; `openssl rand -base64 32`) is required in
production. Back it up: without it, stored NINs can't be read again and duplicates go
undetected. Dev and test have fallback keys.

## Open items

- The NIN format check is still provisional (`NationalIds`); officers check the card by eye.
- Vendor or NIRA check (V1), selfie liveness, refugee ID and passport (V2): later.
