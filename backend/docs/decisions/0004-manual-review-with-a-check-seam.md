# 0004: Identity verification is manual review, with a seam for an automated check

- Status: accepted
- Date: 2026-12-30

## Context
Members prove who they are with their national ID (M7). Staff can check the photos by eye, but
that cannot catch a well-made forgery or a genuine card used by someone else. Providers can check
a NIN against NIRA's records: Laboremus Streamline (a Ugandan aggregator over NIRA's API), Smile
ID, or NIRA directly under an agreement. We looked at Streamline's documentation on 2026-12-30:

- the data match needs the NIN, the **9-digit card number** and at least one of the names or date
  of birth, and answers one yes/no (`matchingStatus`) with `cardStatus` and `ninStatus`;
- a separate face match compares a selfie with NIRA's photo of that person;
- both are **asynchronous**: submit, then poll for the result (no webhooks documented);
- pricing, rate limits, an SLA, onboarding terms and where the data is kept are not public.

Choosing a provider needs a commercial conversation (price per check, NIRA authorisation, a data
processing agreement under the DPPA 2019, hosting) that has not happened yet.

## Decision
- **A person decides.** An officer approves or rejects every submission. An automated check only
  adds information to the review screen; it never approves, rejects or blocks a decision.
- **The card number is collected now** (9 digits, sealed like the NIN, shown masked, revealed with
  the NIN under `nin:read-full`), so adding a provider later does not mean asking every member again.
- **The check runs in a background job**, never inside the member's request or a database
  transaction: `IdentityChecker` (in `verification.application`) is called by `RunIdentityChecks`
  every minute on one server (ShedLock). An adapter may answer PENDING with the provider's
  reference; the job asks again with it. A failure counts as an attempt; after
  `VERIFICATION_CHECK_MAX_ATTEMPTS` (10) the result is ERROR and the officer reviews by eye.
- **Two results are stored apart**: `data_match` (the typed details) and `face_match` (the
  selfie), each NOT_CHECKED, PENDING, MATCH, MISMATCH, NOT_FOUND or ERROR, with the provider, its
  reference and a short explanation.
- **M7 ships only `ManualReviewOnly`**: `enabled()` is false, so submissions are stored
  NOT_CHECKED and never queued.

## Consequences
- Adding a provider is one adapter bean (and its configuration), plus a `FilesApi` method to read
  the selfie's bytes for a face match. That method changes a public API and needs a decision then.
- The provider will receive NINs, card numbers and selfies: a data processing agreement, the
  privacy notice and the PDPO registration must cover it before it is switched on.
- Officers see the check's answer next to the photos. Because it never decides, a provider outage
  slows nothing down.
- The NIN format check stays provisional (`NationalIds`). Streamline's sandbox shows NINs as
  `CM`/`CF`, 6 digits, 2 letters, 4 digits; that is not confirmed for real cards.
