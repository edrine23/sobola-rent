# Feature 8: Plans and subscriptions

Landlord packages and the subscription that pays for them. It is the first payment purpose
(`SUBSCRIPTION_FEE`). Package `feature/subscriptions`. Decisions SB1–SB14 were agreed on 6 Nov 2026.

| Slice | Branch | Status |
|---|---|---|
| 8a catalogue, offer, pay, renew, grace and lapse, upgrade and downgrade, cancel, grants, limits contract (V14) | `feature/subscriptions-core` | **this PR** |
| landlord application creates the offer and grants LANDLORD on the first ACTIVE | Feature 9 | |
| property feature implements `LandlordUsage` and checks `LandlordEntitlements` | Property feature | |

## Plans (SB2–SB4)

- A **plan** (`STARTER`) has a name, an order, and an `active` flag. Retiring a plan hides it from
  new members, but existing subscribers keep renewing on it.
- A **plan version** holds the monthly and yearly UGX prices and the limits `max_properties`,
  `max_blocks_per_property` and `max_units_per_block`. NULL means unlimited.
- A version **never changes**: the app role cannot UPDATE or DELETE it. Changing a price or a
  limit means publishing the next version.
- New subscribers buy the newest version. Existing subscribers renew on the newest version whose
  `renewals_from` has passed. On a price rise, `renewals_from` is set to publish time +
  `SUBSCRIPTION_PRICE_NOTICE_DAYS` (30), and everyone on the plan whose period price rose gets an
  email.

## Lifecycle (SB5, SB6, SB13)

```
offer ─► PENDING_PAYMENT ──pay──► ACTIVE ──period ends──► GRACE ──grace ends──► LAPSED
                                   ▲  │ cancel: runs to the end ──► CANCELLED     │
                                   │  └──── pay (renewal) ◄── GRACE               │
                                   └──────────── pay (reactivation) ◄─────────────┘
```

| State | Listings visible | May add properties, units, tenants |
|---|---|---|
| PENDING_PAYMENT | no | no |
| ACTIVE, GRACE | yes | yes |
| LAPSED | no | no (existing tenancies, rent records and maintenance are untouched) |
| CANCELLED | no | no |

- **Periods are whole Kampala days.** `current_period_end` is the start of the first unpaid day;
  the API also returns `lastPaidDay`. Months are calendar months measured from the anchor day,
  so there is no drift: 31 Jan → 28 Feb → 31 Mar.
- **Renewal is manual**, because mobile money cannot be pulled. Reminders go out 7, 3 and 1 days
  before the last paid day, once each per period, by email and SMS.
- Paying **early, or during grace**, adds the period to the end of the paid time, so grace days
  are not free days. Paying **after a lapse** starts a fresh period today. A renewal can be paid
  from `SUBSCRIPTION_RENEWAL_WINDOW_DAYS` (30) before the end; earlier returns 422
  `SUBSCRIPTION_RENEWAL_NOT_OPEN`.
- Grace lasts `SUBSCRIPTION_GRACE_DAYS` (7). Cancelling turns renewal off: the paid time runs out,
  then the subscription ends with no grace. `DELETE /me/subscription/cancel` undoes a cancel
  until then. A cancelled row is final; the next offer creates a new row.
- `SubscriptionJobs.run()` runs hourly (`app.subscriptions.lifecycle-cron`, ShedLock). Each step is
  checked against stored times, so a late run delays a change but never skips one.

## Money: charges (SB1, SB5, SB7, SB8)

Every request for money first writes a `subscription_charge`. The charge freezes the kind
(`FIRST`, `RENEWAL`, `REACTIVATION`, `UPGRADE`), the exact plan version, the period and the
amount. `payments.purpose_ref` points at the charge, so money is applied to exactly what the member
agreed to, whatever changed in between.

- **One charge in flight per subscription** (partial unique index). A second "Pay" while one waits
  returns 409 `SUBSCRIPTION_PAYMENT_IN_PROGRESS`. A charge left OPEN with no payment (the request
  died between steps) is voided after 2 minutes.
- Steps: (1) charge committed, (2) `Payments.start` with no transaction open, (3) the payment is
  linked with a plain UPDATE, so it can never conflict with a fast webhook. All of it runs under
  the `Idempotency-Key`.
- `SubscriptionFee.onSucceeded` runs inside the payment's settling transaction. The ledger
  posting and the new period commit together. A charge already given up on (VOID or FAILED)
  is still applied if its money arrives, because the member paid. Money for a CANCELLED row is
  logged and written to the history as `PAID_AFTER_END` for a refund (7b).
- **SB8:** every payment and upgrade sends `subscriptionTermsVersion`, which is recorded as a
  `SUBSCRIPTION_TERMS` acceptance (a new legal document type: publish counsel's text before
  production).

## Changing plan (SB7)

`POST /me/subscription/change {planCode, billingPeriod, method?, phone?, subscriptionTermsVersion?}`

- **Upgrade** (ACTIVE, and the new plan costs more for the current period): the new plan applies at
  once when the prorated difference is paid. The difference is remaining days × daily difference,
  rounded **up** to a whole shilling. A different `billingPeriod` takes effect at renewal.
- **Anything else** (a downgrade, a period switch, or any change outside ACTIVE) is scheduled
  for the next period, and no money moves. A smaller plan must fit current usage, otherwise 422
  `PLAN_LIMIT_EXCEEDED` with what is over in `detail`. This is checked again when the renewal is
  paid.
- Choosing what you already have clears a scheduled change, as does `DELETE /me/subscription/change`.

## For feature developers (SB10, SB11)

```java
// Property feature, inside its own transaction:
locks.lock(LandlordEntitlements.capacityLock(landlordId));
Entitlement e = entitlements.current(landlordId).orElseThrow(...);
if (!e.allowsGrowth()) -> 403/422 (lapsed, unpaid)
if (!Entitlement.fits(e.maxProperties(), countProperties(landlordId) + 1)) -> 422 PLAN_LIMIT_EXCEEDED
```

- Implement `LandlordUsage` so that downgrades can be checked. Until then, usage is zero.
- `Subscriptions.offer(userId, planCode, period)` (MANDATORY transaction) creates the
  PENDING_PAYMENT subscription. Feature 9 calls it after approval.
- Listen to `SubscriptionChanged` with `@TransactionalEventListener`, for example to grant
  LANDLORD on the first ACTIVE or to hide listings on LAPSED.

## Endpoints

| | Permission |
|---|---|
| `GET /api/v1/plans`, `/plans/{code}` | public |
| `GET /api/v1/me/subscription` | signed in (own only) |
| `POST /me/subscription/payments`, `/change` (Idempotency-Key) | signed in |
| `DELETE /me/subscription/change`, `POST`/`DELETE /me/subscription/cancel` | signed in |
| `GET /admin/plans`, `/admin/plans/{id}` | `plan:manage` or `subscription:read` |
| `POST /admin/plans`, `/admin/plans/{id}/versions`, `PATCH /admin/plans/{id}` | `plan:manage` (PLATFORM, SUPER) |
| `GET /admin/subscriptions?status=&userId=`, `/admin/subscriptions/{id}` | `subscription:read` (SUPPORT, FINANCE, PLATFORM, SUPER) |
| `POST /admin/subscriptions/grants` | `subscription:grant` (PLATFORM, SUPER), audited |

## Grants (SB9)

Staff give a member (never a staff account) free time on a plan up to, but not including,
`endsOn`, which is at most 24 months ahead. A reason is required and the grant is audited. No
charge or ledger entry is made. If the member is already covered past `endsOn`, the grant returns
422 `SUBSCRIPTION_GRANT_INVALID`. When the free time runs out, the subscription goes into grace
like any other period.

## Data (V14)

`plans`, `plan_versions` (immutable), `subscriptions` (one non-cancelled per user),
`subscription_charges`, `subscription_events` (append-only history), new permissions, and
`SUBSCRIPTION_TERMS` added to `legal_documents`.

## Open items

- A payment that stays PENDING blocks a new attempt until the provider fails or expires it
  (`PAYMENT_EXPIRY_HOURS`, 24). Revisit once the real provider's timeout is known.
- Subscription fees and URA EFRIS receipts: same question as PC10, for the accountant.
- Counsel to provide the subscription terms (non-refundable fee, grace, lapse effects).
