# 0001: Spring Modulith modular monolith

- Status: accepted
- Date: 2026-12-11

## Context
The old backend was a hand-built modular monolith. Each feature had a `contract/` package, and
custom ArchUnit rules kept the boundaries. It worked, but naming drifted (`*Service`, `*Records`,
`*Views` next to use-case classes), notifications sat in `infrastructure/`, and cross-feature
reactions were direct calls.

## Decision
Use Spring Modulith 2.x. Each direct sub-package of `com.sobolarent` is a module:
- Only a module's base package is public: its `<Module>Api`, events and public types.
- `platform` is a shared OPEN module.
- Boundaries and cycles are checked by `ApplicationModules.verify()` (`ModularityTest`).
- Modules react to each other through `@ApplicationModuleListener` events, backed by the JDBC
  event publication registry, so a reaction survives a crash and is retried.

## Consequences
- The boundary rules come from the framework and are documented by it: `Documenter` writes
  diagrams to `target/spring-modulith-docs`.
- The notifications delivery outbox stays its own table. It needs priority, daily caps and
  expiry, which the event registry does not offer.
- Each module may list its `allowedDependencies`, so a new coupling is an explicit change.
