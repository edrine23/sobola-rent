# CLAUDE.md: Sobola Rent backend

Instructions for Claude Code (and humans) working in `backend/`. The roadmap is in
[`plan.md`](plan.md): always check which milestone is being worked on, and update it when it moves.

## What this is
Sobola Rent is a rental-management and marketplace platform for **Uganda**.
- **Members**: everyone who signs up gets the MEMBER role.
- **Landlords**: members who are approved and pay a subscription get LANDLORD. They manage
  properties, blocks and units, publish listings and handle their tenants.
- **Tenants**: "tenant" is not a role. A tenancy links a member to a unit.
- **Staff** use separate `@sobolarent.com` accounts with ranked roles.

**Rule P1: Sobola never holds rent.** Rent settles to the landlord. Sobola earns from
subscriptions.

Uganda specifics everywhere:
- `+256` phone numbers
- NIN national IDs
- UGX amounts as `long` (no decimals)
- business time zone `Africa/Kampala`
- SMS through Africa's Talking, email through SES

## Stack
- Java 25, Spring Boot 4.2, Spring Modulith 2.2, Spring Security, Spring Data JPA
- Flyway on PostgreSQL 18
- Testcontainers, ArchUnit, Spotless (palantir-java-format), JaCoCo, Lombok
- Runs as one container behind Caddy, on one EC2 host in `af-south-1` (see `docs/runbooks/`)

## Commands (run from `backend/`)
| What | Command |
|---|---|
| Start Postgres and Mailpit | `docker compose up -d` (copy `.env.example` to `.env` first) |
| Run the app | `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` |
| Format the code | `./mvnw spotless:apply` |
| Fast tests (no Docker) | `./mvnw test -DexcludedGroups=integration` |
| Everything CI runs | `./mvnw spotless:check verify` (needs Docker for Testcontainers) |
| Check the Postman files | `node postman/validate.mjs` |
| API docs (Swagger) | http://localhost:8080/swagger-ui.html while the app runs (off in prod) |
| Module diagrams | written to `target/spring-modulith-docs/` by `ModularityTest` |

Run `spotless:apply` before every commit; CI fails on unformatted code.

## Structure
Base package: `com.sobolarent`. Every direct sub-package is a **Spring Modulith application
module**.

```
com.sobolarent
├── SobolaRentApplication          @Modulithic(sharedModules = "platform")
├── platform/                      OPEN shared module: technical building blocks only
│   ├── error/ security/ audit/ time/ validation/ web/ persistence/
│   └── idempotency/ settings/ ratelimit/ storage/ antivirus/ media/ support/
└── <module>/                      one per business capability (identity, payments, …)
    ├── package-info.java          @ApplicationModule(displayName, allowedDependencies)
    ├── <Module>Api.java           the PUBLIC facade other modules may call (an interface)
    ├── <Something>Event.java      PUBLIC event records other modules may listen to
    ├── <PublicType>.java          other public value types/enums the API needs
    ├── web/                       controllers + *Request / *Response records    (internal)
    ├── application/               one class per use case, plus the Api implementation (internal)
    ├── domain/                    entities, value objects, domain rules, repositories (internal)
    ├── persistence/               JdbcClient stores, custom queries (internal, only if needed)
    └── config/                    @ConfigurationProperties, settings, jobs wiring (internal)
```

### Module rules
- **Only a module's base package is public.** Other modules may use `<Module>Api`, its events and
  its public types, never anything in a sub-package. `ModularityTest` (`ApplicationModules.verify()`)
  enforces this, along with no cycles.
- Declare dependencies explicitly in `package-info.java` (`allowedDependencies = {"identity", "files"}`)
  so new couplings are a visible decision.
- Prefer **events** over calls when the other module only needs to react: publish with
  `ApplicationEventPublisher`, listen with `@ApplicationModuleListener` (async, after commit,
  stored in the Modulith event publication registry and retried). Use a direct `<Module>Api`
  call only when the caller needs an answer now.
- `platform` must never depend on a feature module (`ApplicationArchitectureTest`). If two
  modules need the same small type (e.g. `Money`, `PhoneNumber`), it goes in `platform`.
- When a module needs a policy decided by another module, the owning module defines an
  interface in its base package and the other module implements it. Example: `files` defines
  `FileAccessPolicy`; `verification` implements it for KYC documents.

### Naming
| Kind | Rule | Example |
|---|---|---|
| Use case | `VerbNoun`, one public method `handle(...)` or a clear verb | `RegisterMember`, `ApproveVerification` |
| Module facade | `<Module>Api` (interface) + `<Module>ApiImpl` in `application/` | `PaymentsApi` |
| Controller | `<Area>Controller`, thin: validate, call a use case, map the response | `MeSessionsController` |
| DTOs | records in `web/`: `<Action>Request`, `<Thing>Response` | `LoginRequest`, `SessionResponse` |
| Events | past tense, a record in the module base package | `MemberRegistered`, `SubscriptionActivated` |
| Errors | enum `<Module>ErrorCode` implementing `platform.error.ErrorCode` | `IdentityErrorCode.ACCOUNT_LOCKED` |
| Jobs | `<Module>Jobs` in `config/`, ShedLock-guarded, cron `-` disables in tests | `SubscriptionJobs` |

Do not create `*Service`, `*Manager`, `*Helper` or `*Utils` classes, or grab-bag `*Records` files.

## API conventions
- Paths: `/api/v1/...`, grouped by actor:
  - `/auth/**` for sign-in flows
  - public resources (`/plans`, `/legal/**`)
  - `/me/**` for the signed-in member's own data
  - `/landlord/**` for a landlord's portfolio
  - `/admin/**` for staff
- JSON fields in camelCase. Ids are UUIDv7 (`platform.support.UuidV7`). Human references look
  like `PAY-2026-000001`.
- **Errors** are RFC 9457 `ProblemDetail` with a stable `code` and the `traceId`. Throw the
  `platform.error.ApiException` subtypes (`NotFound`, `Conflict`, `BusinessRuleViolation`, …) with
  a module `ErrorCode`. Never return ad-hoc error bodies.
- **Security**: every endpoint has `@PreAuthorize` with a permission (`hasAuthority('user:suspend')`)
  or is listed in the module's `PublicEndpoints` bean. The app refuses to start otherwise. Staff
  actions also check the hierarchy: you may act only on roles strictly below your own.
- **Money endpoints** require an `Idempotency-Key` header (`platform.idempotency`).
- Pagination: `?page=&size=&sort=` (size at most 100). Responses use `platform.web.PageResponse`:
  `{ items, page, size, totalElements, totalPages, hasNext }`.
- **Time**: inject `platform.time.BusinessClock`. Never call `Instant.now()`, `LocalDate.now()` and
  similar (ArchUnit fails the build). Store `timestamptz` in UTC. Business dates are Kampala days.
- **Audit**: `platform.audit.AuditTrail` records every staff action and every read of sensitive
  data (full NIN, ID photos, payments). It must run inside the caller's transaction.
- **Messages to users** (email/SMS text) come from `MessageSource` bundles
  (`messages_en.properties`), never from string literals in Java. Luganda and Swahili come later.

## Persistence
- One PostgreSQL schema, `sobola_rent`. **Three roles**:
  - superuser, for administration only
  - `sobola_migrator`, which owns the schema and runs Flyway
  - `sobola_app`, which has row access only (`deploy/postgres/init/01-roles.sh`)
- Write migrations as if the app cannot alter tables, because it can't.
- **JPA** for aggregates (entities with behaviour). **`JdbcClient`** only for:
  - append-only logs (audit, events, ledger lines)
  - bulk jobs and reports
  - `SELECT … FOR UPDATE SKIP LOCKED` queues

  Do not mix the two styles for the same table.
- Transactions: `org.springframework.transaction.annotation.Transactional` on use cases, never
  on controllers. `jakarta.transaction.Transactional` is forbidden (ArchUnit).
- **Migrations**:
  - `src/main/resources/db/migration/V<NNN>__<module>_<what>.sql`, for example `V012__identity_sessions.sql`.
  - Numbers are global and increase by one; check the folder for the highest number before adding a file.
  - **Never edit a migration that has been merged to `dev`.** Add a new one instead.
  - Every migration must work with the **previous** release's code (expand, then contract), so a
    rollback never needs a schema rollback.
  - Append-only tables get a trigger that blocks `UPDATE`/`DELETE`.
  - Sensitive columns (NIN, message bodies, sealed files) are encrypted with AES-GCM in the app.
    Searchable ones also get a blind-index HMAC.

## Testing
- **Unit tests** (`*Test`): domain rules and use cases with fakes. Fast, no Spring context.
- **Integration tests** (`*IntegrationTest`): extend `testsupport.AbstractIntegrationTest`, which
  provides a real Postgres 18 through Testcontainers, set up with the production roles. Test
  through HTTP (MockMvc or `RestClient`) as a black box: status, `code`, body.
  - Cover the happy path.
  - Cover the auth failures: 401 without a token, 403 with the wrong permission or hierarchy.
  - Cover each business rule the milestone lists.
- **Module tests**: `@ApplicationModuleTest` for a module in isolation, and `Scenario` for
  event flows.
- **Architecture**: `ModularityTest` and `ApplicationArchitectureTest` must stay green. Add a rule
  there rather than writing it in a review comment.
- Jobs and schedulers are triggered by hand in tests (crons set to `-` in `application-test.yaml`).
- Do not mock the database. Do not weaken a test to make it pass: fix the code, or ask.

## Git and pull requests
- Branches:
  - `main` is production: every commit there is a published image.
  - `dev` is the integration branch.
  - Work happens on short-lived branches cut from `dev`: `feature/<module>-<what>`,
    `fix/<what>`, `chore/<what>`, `docs/<what>`.
- **PR titles follow Conventional Commits**, because they become the squash commit:
  `feat(identity): rotating refresh tokens`, `fix(payments): …`, `docs: …`. CI checks this.
- Squash-merge into `dev`. A release is a PR from `dev` to `main` titled `release: YYYY-MM-DD`.
- Commit messages: an imperative subject under about 70 characters, a blank line, then *why*.
- Never commit `.env`, keys or real personal data. Never push to `main` or `dev` directly. Do not
  commit or push unless the user asks.

## Definition of Done: a milestone (or slice of one)
Work through this list before you call a milestone done. Report honestly any box you could not tick.
1. **Code**: the endpoints and rules in the milestone's section of `plan.md` are implemented in the
   module layout above.
2. **Tests**: unit and integration tests cover the rules and auth failures, and
   `./mvnw spotless:check verify` is green. Without Docker, say that the integration tests did not run locally.
3. **Docs**: `docs/features/<module>.md` describes the behaviour, rules, settings and endpoints as
   built. Add an ADR in `docs/decisions/` for any decision someone would later ask "why?" about.
4. **Swagger**: every endpoint has `@Operation` (summary, description) and an `@ApiResponse` per
   answer naming its error codes; every controller has a `@Tag`; request and response fields have
   `@Schema(example = …)`. `ApplicationArchitectureTest` fails the build otherwise. Check the page at
   `/swagger-ui.html` (see `docs/features/platform.md`).
5. **Postman**: create or update `postman/collections/M<NN>-<module>.postman_collection.json` by
   following the `postman-collection` skill (`.claude/skills/postman-collection/SKILL.md`). It
   must cover every new or changed endpoint, include the key error cases, and pass
   `node postman/validate.mjs`.
6. **Plan**: tick the milestone's checklist in `plan.md` and set its status in the milestone table.
7. **Hand-off**: summarise what changed, the import steps for the Postman file, and anything still
   open.

## Porting from the old project
The previous implementation is at `E:\projects\sobola-rent-backend` (package
`com.idipoedrine.sobola_rent_backend`). **Read it, never modify it.**
- Its business rules are proven and specified in its `docs/features/*.md`. Port the rules, SQL and
  tests faithfully.
- Its structure is not the target. Translate it as follows:

| Old | New |
|---|---|
| `feature/<x>/contract/*` | `<x>/<X>Api` and public types in the module base package |
| `feature/<x>/api/*` | `<x>/web/` |
| `*Service`, `*Records`, `*Views` | split into `VerbNoun` use cases; DTOs into `web/` |
| `infrastructure/<x>` | `platform/<x>`, except notifications, which is its own module |
| `V<n>__*.sql` | rewritten as new `V<NNN>__<module>_*.sql` files: one clean history, no edits of old ones |
| Messages in Java (`*Messages`) | `messages_en.properties` keys |

- When the old code and `plan.md` disagree, follow `plan.md` and mention the difference.

## Ask before you…
- add a dependency, a new module, or a cross-module dependency not listed in `plan.md`;
- change a public `<Module>Api`, an event, or a merged migration;
- change security rules, roles or permissions;
- do anything that touches production (`deploy/`, workflows that deploy, secrets).
