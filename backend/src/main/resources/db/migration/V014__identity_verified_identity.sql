-- V014: the account side of identity verification (M7). Set by identity when staff approve a
-- member's national ID (IdentityApi.recordVerifiedIdentity), cleared when it is revoked. Nullable,
-- so the previous release's code is unaffected.
ALTER TABLE user_account ADD COLUMN identity_verified_at TIMESTAMPTZ;
