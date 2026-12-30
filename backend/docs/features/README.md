# Feature specs

One file per module: behaviour, business rules, settings and endpoints **as built**.

The files here were carried over from the old `sobola-rent-backend` repository and are the specs
we port from. They still mention old package paths (`feature/<x>/contract`, `infrastructure/…`),
decision ids (D1, O14, …) and old migration numbers. When a module's milestone is done, its file is
rewritten to describe the new implementation (see the Definition of Done in `CLAUDE.md`).
`notifications.md` (M4), `identity.md` (M3, M5), `files.md` (M6), `verification.md` (M7) and
`legal.md` (M8) describe the new implementation. New modules add their own file.
