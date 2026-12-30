# Identity verification (M7)

A member proves who they are with their national ID; staff review it. Tenancy and landlord
applications will require it. Module `com.sobolarent.verification` (depends on `identity`,
`files` and `notifications`). Migrations `V014__identity_verified_identity.sql` and
`V015__verification_identity_checks.sql`. Decision: [ADR 0004](../decisions/0004-manual-review-with-a-check-seam.md).

## For client developers: the member flow

1. The member has a **verified email and phone** (otherwise 403 `EMAIL_NOT_VERIFIED` /
   `PHONE_NOT_VERIFIED`).
2. Upload three photos with `POST /api/v1/files`, `purpose=KYC_DOCUMENT`: the card's **front**,
   its **back**, and a **selfie holding the card**.
3. `POST /api/v1/me/identity-verification`:

```json
{ "nin": "CM95012345ABCD", "cardNumber": "012345678", "surname": "OKELLO",
  "givenNames": "Jane Mary", "dateOfBirth": "1995-03-14",
  "frontFileId": "…", "backFileId": "…", "selfieFileId": "…" }
```

4. Show `GET /api/v1/me/identity-verification`: `status` is `NOT_STARTED`, `SUBMITTED`,
   `IN_REVIEW`, `VERIFIED`, `REJECTED` or `REVOKED`. After a rejection, show `rejectionReason`
   and `note`; offer "submit again" only when `canSubmit` is true.
5. `GET /api/v1/me` has `identityVerified`. Once verified, the account's names are the ones on the
   card (given names as first name, surname as last name); only support can change them.

| Error | When |
|---|---|
| 400 `VALIDATION_FAILED` | a missing field, a NIN that is not 14 letters and digits starting with 2 letters, a card number that is not 9 digits, a name over 50 characters |
| 404 `FILE_NOT_FOUND` | an upload that does not exist or is not the member's (nothing is kept) |
| 409 `VERIFICATION_ALREADY_OPEN` / `IDENTITY_ALREADY_VERIFIED` | one at a time; already done |
| 409 `FILE_NOT_READY` / `FILE_ALREADY_ATTACHED` | an upload still being scanned; already used |
| 422 `UNDERAGE` / `DATE_OF_BIRTH_INVALID` | under 18; in the future or over 120 years ago |
| 422 `VERIFICATION_BLOCKED` | after a DUPLICATE or SUSPECTED_FRAUD rejection, or a revocation: contact support |
| 422 `VERIFICATION_FILES_NOT_DISTINCT` | the same upload used twice |
| 422 `STAFF_ACCOUNT_NOT_ELIGIBLE` | staff accounts are not verified as members |
| 422 `FILE_WRONG_PURPOSE` | an upload made for another purpose |
| 429 `VERIFICATION_SUBMISSION_LIMIT` | more than 5 submissions in 30 days; see `Retry-After` |

## Staff endpoints (`/api/v1/admin/identity-verifications`)

| Endpoint | Permission | Notes |
|---|---|---|
| `GET /summary` | `verification:review` | waiting, in review, oldest |
| `GET ?status=&page=&size=&sort=` | `verification:review` | open ones oldest first by default; masked NIN, `possibleDuplicate`, check results |
| `GET /{id}` | `verification:review` | full view, **audited** `verification.viewed` |
| `POST /next` | `verification:review` | the one you hold, else claims the oldest free one; 204 when empty |
| `POST /{id}/claim` · `DELETE /{id}/claim` | `verification:review` | take / renew · give back |
| `POST /{id}/approve` `{"note"?}` | `verification:review` | you must hold the claim; body optional |
| `POST /{id}/reject` `{"reason","note"?}` | `verification:review` | note required for `OTHER`; the member reads it |
| `POST /{id}/revoke` `{"reason"}` | `verification:revoke` | VERIFIED only |
| `POST /{id}/nin` `{"reason"}` | `nin:read-full` | the full NIN and card number, **audited** with the reason, `Cache-Control: no-store` |

Errors: 404 `VERIFICATION_NOT_FOUND`; 403 `CANNOT_REVIEW_OWN_VERIFICATION`; 409
`VERIFICATION_CLAIMED_BY_ANOTHER`, `VERIFICATION_CLAIM_REQUIRED`, `VERIFICATION_STATUS_CONFLICT`,
`NIN_ALREADY_VERIFIED`; 422 `REJECTION_NOTE_REQUIRED`.

Rejection reasons: `BLURRY_DOCUMENT`, `NAME_MISMATCH`, `DOB_MISMATCH`, `EXPIRED_DOCUMENT`,
`SELFIE_MISMATCH`, `DUPLICATE`, `SUSPECTED_FRAUD`, `OTHER`.

| Role | review | revoke | full NIN | ID photos |
|---|---|---|---|---|
| SUPER_ADMIN | yes | yes | yes | always (`file:read-sensitive`) |
| PLATFORM_ADMIN | yes | yes | no | only while holding the claim |
| VERIFICATION_OFFICER | yes | no | yes | always (`file:read-sensitive`) |

Every staff view of a photo is audited by the files module (`file.viewed`). The subjects are
always members (staff cannot submit), so the staff hierarchy does not apply here.

## Rules

- **Who may submit**: a verified email and phone, not a staff account, 18 or older on the date of
  birth given (business date in Kampala), three different uploads of the member's own with purpose
  `KYC_DOCUMENT`. One open submission at a time; none after a verification. A per-member advisory
  lock stops a double tap creating two.
- **Limit**: `VERIFICATION_SUBMISSIONS_PER_30_DAYS` (5) counts every submission, rejected ones
  included; the 429 says when the oldest leaves the window.
- **Blocked**: after a DUPLICATE or SUSPECTED_FRAUD rejection, or a revocation, a new submission
  needs support (422 `VERIFICATION_BLOCKED`).
- **Claims**: one officer per submission. A claim lasts `VERIFICATION_CLAIM_MINUTES` (30) and then
  anyone may take it over. `next` uses `FOR UPDATE SKIP LOCKED`, so two officers asking together
  get different rows. Nobody reviews, revokes or reveals their own submission, even a member who
  later became staff (403 `CANNOT_REVIEW_OWN_VERIFICATION`). `@Version` turns two officers acting
  at the same moment into a 409 `CONCURRENT_UPDATE`.
- **Duplicates**: a NIN already verified on another account is accepted, flagged
  (`possibleDuplicate`, `sameNinElsewhere`), and cannot be approved (409 `NIN_ALREADY_VERIFIED`):
  reject it as DUPLICATE. A unique index on verified NINs settles a race.
- **Approval**: in one transaction the row becomes VERIFIED, identity adopts the given names and
  surname as first and last name and sets `user_account.identity_verified_at`
  (`IdentityApi.recordVerifiedIdentity`), and the member is told by email and SMS. An approval note
  stays internal.
- **Rejection**: the member is told the reason, the reviewer's note, and whether they may submit
  again.
- **Revocation**: clears the account's verified status at once
  (`IdentityApi.clearVerifiedIdentity`); the names stay; the member is told; a new submission needs
  support.
- **Retention**: photos of a verified identity are kept; `VERIFICATION_REJECTED_FILES_RETENTION_DAYS`
  (90) after a rejection, `VERIFICATION_REVOKED_FILES_RETENTION_DAYS` (730) after a revocation (the
  files module deletes them then). Deleting a verified member's photos after account closure comes
  with account closure. Counsel to confirm the numbers before launch.

## The automated check (ADR 0004)

An `IdentityChecker` may check the typed details (data match) and the selfie (face match) against
NIRA's records, through a provider. It **never decides**: the officer sees `check.dataMatch`,
`check.faceMatch`, the provider and its explanation next to the photos.

- M7 ships only `ManualReviewOnly`: `enabled()` is false, every submission is stored `NOT_CHECKED`
  and nothing is queued.
- With a provider, a submission starts `PENDING`. `RunIdentityChecks` (job `verification.checks`,
  every minute, ShedLock) asks the provider outside any transaction; PENDING answers are asked again
  with the provider's reference; a failure counts as an attempt; after
  `VERIFICATION_CHECK_MAX_ATTEMPTS` (10) the open results become `ERROR`.
- Results: `NOT_CHECKED`, `PENDING`, `MATCH`, `MISMATCH`, `NOT_FOUND`, `ERROR`.

## Settings (runtime)

| Key | Default | Range |
|---|---|---|
| `VERIFICATION_SUBMISSIONS_PER_30_DAYS` | 5 | 1–50 |
| `VERIFICATION_CLAIM_MINUTES` | 30 | 5–480 |
| `VERIFICATION_REJECTED_FILES_RETENTION_DAYS` | 90 | 7–3650 |
| `VERIFICATION_REVOKED_FILES_RETENTION_DAYS` | 730 | 30–3650 |
| `VERIFICATION_CHECK_MAX_ATTEMPTS` | 10 | 1–100 |

## Configuration

| Variable | Prod | Dev / tests |
|---|---|---|
| `NIN_ENCRYPTION_KEY` | required (32 random bytes, Base64: `openssl rand -base64 32`), **back it up** | built-in fallback |

Without the key stored NINs and card numbers can never be read again and duplicates go undetected.
`app.verification.jobs.check-cron` (every minute; `-` in tests).

## For feature developers

```java
verificationApi.isVerified(otherUserId);        // e.g. a tenant being enrolled
verificationApi.verifiedIdentity(otherUserId);  // names and date of birth as on the card, never the NIN
identityApi.findAccount(userId);                // the account: verified email, phone, identity, staff
```

Both facades join the caller's transaction.

## Data model

- `identity_verification` (`V015`): one row per submission. `nin_encrypted` and
  `card_number_encrypted` (AES-GCM bound to the member's id, each in its own context), `nin_hash`
  (HMAC blind index, hex), `nin_masked` and `card_number_masked`, names and date of birth as on the
  card, the three file ids, `status`, `data_match` and `face_match` with the check's provider,
  reference, detail, attempts and time, `duplicate_of_user_id`, claim, decision and revocation
  columns. Partial unique indexes: one VERIFIED row per NIN, one open and one VERIFIED row per
  member.
- `user_account.identity_verified_at` (`V014`, identity's table).
- Permissions `verification:review`, `verification:revoke`, `nin:read-full` (`V015`).

## Audit actions

`verification.submitted`, `verification.viewed`, `verification.approved`, `verification.rejected`,
`verification.revoked`, `verification.nin_revealed` (reason recorded, never the numbers).

## Code map

| Where | What |
|---|---|
| `verification/VerificationApi`, `VerifiedIdentity` | what other modules use |
| `identity/IdentityApi`, `MemberAccount` | identity's facade, used by verification |
| `verification/application/SubmitIdentityVerification`, `ViewMyIdentityVerification` | the member side |
| `verification/application/ViewVerificationQueue`, `ViewVerification`, `ClaimVerification`, `ClaimNextVerification` | the queue |
| `verification/application/ApproveVerification`, `RejectVerification`, `RevokeVerification`, `RevealIdNumbers` | decisions and reveals |
| `verification/application/NinProtector` | the only class that sees the numbers in clear |
| `verification/application/IdentityChecker`, `RunIdentityChecks`, `config/VerificationJobs` | the automated check |
| `verification/application/KycFileAccessPolicy` | the claim holder may open the photos |
| `verification/application/VerificationMessages` | email and SMS (`notification.verification.*`) |

## Differences from the old implementation

- The card number is collected, sealed and revealed with the NIN (ADR 0004).
- The automated check runs in a background job with separate data and face results (the old
  `check_result` was set synchronously during submission).
- The signed-in user's snapshot (`AuthenticatedUser`) carries no verification flags; verification
  asks `IdentityApi`, and nothing needs refreshing after a decision.
- Revealing and revoking also refuse your own submission.
- Table `identity_verification` (singular), without `deleted_at`, `created_by`, `updated_by`;
  settings renamed `VERIFICATION_*`; message text in `messages.properties`.

## Open items

- The NIN format check is still provisional (`NationalIds`); officers check the card by eye.
- A provider adapter (Streamline, Smile ID or NIRA) after the commercial and DPPA questions; it will
  need a `FilesApi` method to read the selfie for a face match.
- Refugee ID and passport; selfie liveness.
