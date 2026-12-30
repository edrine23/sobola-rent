# 0005: Sign-up records the terms through a port that identity owns

- Status: accepted
- Date: 2026-12-30

## Context
Signing up must record which Terms of Service and Privacy Notice versions the person was shown,
in the same transaction: a stale version must stop the sign-up before any account exists or any
code is sent. The legal module owns the documents and acceptances, so identity's `RegisterMember`
needs it.

Legal also needs identity: the change-notice job emails every active member, and the staff view of
a person's records checks the account exists. In the old project identity called legal and legal
called identity, a cycle that Spring Modulith (`ModularityTest`) refuses.

Options considered:
- **Identity depends on legal** (`LegalApi`), legal on nothing: the notice job would then have no way
  to list members.
- **An event** published at sign-up: listeners run after commit, too late to refuse a stale version;
  a synchronous listener that throws would hide a business rule inside event plumbing.
- **A port owned by identity**, implemented by legal: the rule CLAUDE.md already gives for policies
  ("the owning module defines an interface in its base package and the other module implements
  it"), as `files` does with `FileAccessPolicy`.

## Decision
- Identity defines `com.sobolarent.identity.SignUpTerms` with one method,
  `recordAcceptance(userId, termsVersion, privacyVersion)`, called by `RegisterMember` inside its
  transaction.
- Legal implements it (`SignUpTermsAcceptance`, propagation MANDATORY) and depends on `identity`
  and `notifications`. Identity gains no dependency.
- Identity's facade gains `activeMembersAfter(cursor, limit)` for messages to every member.

## Consequences
- The module graph stays a tree: `legal → identity`, never back.
- Identity cannot start without a `SignUpTerms` bean. Any future test that starts identity alone
  must provide one.
- `POST /auth/register` requires `termsVersion` and `privacyVersion`: a breaking change for clients,
  made before any client shipped.
