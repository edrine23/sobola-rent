# 0003: Files depends on the platform only; S3 uses the Apache 4 client

- Status: accepted
- Date: 2026-12-29

## Context
`plan.md` drew `files` as depending on `identity`, and `identity` on `files` (the profile photo):
a cycle the build forbids. Files only needs the signed-in user's id and permissions, which the
platform already gives.

Separately, AWS SDK 2.61's `s3` module brings `apache5-client`, and with it Apache HttpClient 5,
at runtime. Spring's `RestClient` uses HttpClient 5 automatically whenever it is on the classpath,
so every outgoing call of the app (the Africa's Talking SMS sender included) would silently have
changed client, gaining automatic retries on 429 and 503 that honour `Retry-After`. The tests
showed it: a 429 with `Retry-After: 600` made the test client sleep ten minutes.

## Decision
- `files` depends on `platform` only. `identity` depends on `files` (`FilesApi`) for the profile
  photo; later modules (verification, listings, maintenance) do the same.
- The S3 client is built with the Apache 4 client (`apache-client`), set explicitly in
  `StorageConfig`. `apache5-client` and `netty-nio-client` are excluded from the `s3` dependency.

## Consequences
- The module graph stays a tree; any module may store files.
- Outgoing HTTP calls outside S3 keep the client they had, with no hidden retries.
- When moving S3 to HttpClient 5 later, give `RestClient` an explicit request factory first.
