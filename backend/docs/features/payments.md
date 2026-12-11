# Feature 7: Payments core

The shared base for collecting money: a provider port, payments, signed webhooks,
idempotency, a double-entry ledger, and reconciliation. Package `feature/payments`, plus
`infrastructure/idempotency`. Decisions PC1–PC12 (5 Nov 2026). P1 still holds: Sobola never
holds rent.

| Slice | Branch | Status |
|---|---|---|
| 7a port + simulated provider, payments, idempotency, webhook inbox, ledger, reconciliation (V13) | `feature/payments-core` | **this PR** |
| 7b refunds (four-eyes), receipts, finance views, daily settlement report | later | |
| real provider adapter | once the provider is chosen (PC1) | |

## Provider (PC1)

Payments go through the `PaymentGateway` port. Until a provider is chosen, the **simulated**
provider is used (`app.payments.provider=SIMULATED`, the only value for now). **Production
refuses to start with it.** The open question for the user: which provider can settle rent
straight to the landlord's own account (Flutterwave, Pesapal, Yo! Payments, MTN/Airtel
direct)? The adapter is then one class: initiate, query, verify webhook.

## For feature developers

1. Register a `PaymentPurpose` bean: `code()` (e.g. `SUBSCRIPTION_FEE`), `revenueAccount()`
   (a ledger account seeded by migration), `onSucceeded`, `onFailed`. Callbacks run inside
   the transaction that records the outcome.
2. In your endpoint, read the `Idempotency-Key` header and start the payment **outside** your
   own transaction:

```java
return idempotency.run(me, "subscription.pay", key, body, PaymentView.class, () ->
        payments.start(new StartPayment(me, "SUBSCRIPTION_FEE", subscriptionId, 150_000, "UGX",
                PaymentMethod.MOBILE_MONEY, body.phone(), "Basic plan, 1 month")));
```

## For client developers

- Paying endpoints need `Idempotency-Key: <random id, e.g. a UUID>`. Reuse it **only** to retry
  the same request; a retry returns the first answer and never charges twice. Errors:
  400 `IDEMPOTENCY_KEY_REQUIRED` / `IDEMPOTENCY_KEY_INVALID`, 422 `IDEMPOTENCY_KEY_REUSED`
  (same key, different body), 409 `IDEMPOTENCY_REQUEST_IN_PROGRESS`.
- The answer is a payment with `status`: `PENDING` (mobile money: the payer approves on their
  phone; card or bank: open `checkoutUrl`), then `SUCCEEDED`, `FAILED`, `EXPIRED` or
  `NEEDS_REVIEW`. Poll `GET /api/v1/me/payments/{id}`.
- `GET /api/v1/me/payments`: the payer's history.

## Endpoints

| Endpoint | Auth | Notes |
|---|---|---|
| `POST /api/v1/payments/webhooks/{provider}` | public, signed | 401 on a bad signature (nothing stored); 200 fast |
| `GET /api/v1/me/payments` · `/{id}` | signed in | own only; someone else's is 404 |
| `GET /api/v1/admin/payments?status=` | `payment:read` | |
| `GET /api/v1/admin/payments/{id}` | `payment:read` | with ledger lines, masked phone; audited `payment.viewed` |

`payment:read`: SUPER_ADMIN, FINANCE_ADMIN, SUPPORT_ADMIN.

## How a payment settles

```
start: CREATED (committed) -> ask provider (no transaction open) -> PENDING | FAILED
webhook: signature -> inbox row (duplicate event id ignored) -> 200
         -> after commit: ask the provider again -> apply its answer
job every 15 s: inbox events not processed yet
job every minute: payments open > PAYMENT_RECHECK_AFTER_MINUTES (10): ask the provider
```

Applying an answer is one transaction: the status, the ledger entry (debit
`PROVIDER_CLEARING`, credit the purpose's revenue account), and the purpose callback. When the
provider reports a different amount or currency, the payment becomes `NEEDS_REVIEW` and nothing
is credited. A payment still pending after `PAYMENT_EXPIRY_HOURS` (24) becomes `EXPIRED`.

**Safe to race**: a webhook and the job settling the same payment at once are serialised by
the row's version. A unique index allows one `PAYMENT_RECEIVED` entry per payment, and the
callback runs once.

## Concepts

- **Idempotency key**: the client names the attempt, so the server can tell "the same request
  again" (network retry) from "a new request". The first answer is kept and replayed.
- **Double-entry ledger**: each movement is an entry whose lines sum to zero (debit positive,
  credit negative). The database refuses to commit an unbalanced entry (deferred constraint
  trigger). The application can only add rows, never change them.
- **Inbox**: the mirror of the outbox. What arrives is stored first and processed after, so a
  crash mid-processing loses nothing and a redelivery changes nothing.

## Data model (V13)

`payments` (reference `PAY-2026-000001`), `payment_webhook_events`, `idempotency_keys`,
`ledger_accounts` (seeded: `PROVIDER_CLEARING`, `SUBSCRIPTION_REVENUE`), `ledger_entries`,
`ledger_lines`.

## Before real money (gates)

- Choose the provider and confirm direct-to-landlord settlement and its licensing (PC1).
- WAL archiving and point-in-time recovery live (PC11, ops round).
- EFRIS: does Sobola need URA e-receipting for subscription fees? Ask the accountant (PC10).
