# Feature 4: Files

Documents and photos: checked, cleaned, stored privately, shown through short-lived links.
Package `feature/files`, with `infrastructure/storage`, `infrastructure/antivirus` and
`infrastructure/media`. Decisions F1–F11 (4 Nov 2026).

| Slice | Branch | Status |
|---|---|---|
| 4a core: upload, checks, scan, images, storage, links, cleanup, contract, profile photo (V10) | `feature/files-core` | **this PR** |
| access rules for KYC, landlord, listing and maintenance files | with those features | |

## For client developers: three steps

1. **Upload**: `POST /api/v1/files`, `multipart/form-data`, a `file` part and a `purpose` field.
   The answer (201) is final: the file was already checked and scanned.
2. **Use it**: send the returned `id` in the next form (e.g. `PUT /api/v1/me/photo {"fileId"}`).
   An upload never used within 24 hours is deleted.
3. **Show it**: `links.url` / `links.thumbnailUrl` work directly in `<img src>` (prefix the API
   origin). Private links last **5 minutes**: when one answers 403 `FILE_LINK_EXPIRED`, fetch
   `GET /api/v1/files/{id}` (or `/me`) again for fresh links. Public links never expire.

```json
{ "id": "…", "purpose": "PROFILE_PHOTO", "status": "READY", "contentType": "image/jpeg",
  "sizeBytes": 183422, "width": 1600, "height": 1200, "originalName": "me.jpg", "attached": false,
  "links": { "url": "/api/v1/files/…/content?v=main&exp=…&sig=…",
             "thumbnailUrl": "/api/v1/files/…/content?v=thumb&exp=…&sig=…", "expiresAt": "…" } }
```

`status: PENDING_SCAN` (no `links`) means the virus scanner was busy: show "processing" and ask
again in a minute. Mobile: convert HEIC to JPEG before uploading (the iOS picker can).

## Endpoints

| Endpoint | Auth | Returns |
|---|---|---|
| `POST /api/v1/files` | signed in | 201 file + links |
| `GET /api/v1/files/{id}` | signed in, may see it | file + fresh links (not allowed = 404) |
| `DELETE /api/v1/files/{id}` | the uploader | 204; 409 `FILE_IN_USE` if attached |
| `GET /api/v1/files/{id}/content?v=main\|thumb&exp&sig` | **public**: the signature (or a public file) is the permission | the bytes |
| `PUT /api/v1/me/photo` · `DELETE /api/v1/me/photo` | signed in | the photo's links · 204; `/me` now has `photo` |

## Purposes and rules

| Purpose | Types (from the bytes) | Max | Images kept at | Sealed (F8) | Staff need |
|---|---|---|---|---|---|
| `KYC_DOCUMENT` | PDF, JPEG, PNG | 15 MB | 2400 px + 400 px | yes | `file:read-sensitive` (audited) |
| `LANDLORD_DOCUMENT` | PDF, JPEG, PNG | 15 MB | 2400 px + 400 px | yes | `file:read-sensitive` (audited) |
| `LISTING_PHOTO` | JPEG, PNG, WebP | 10 MB | 1600 px + 400 px | no | `user:read` |
| `MAINTENANCE_PHOTO` | JPEG, PNG, WebP | 10 MB | 1600 px + 400 px | no | `user:read` |
| `PROFILE_PHOTO` | JPEG, PNG, WebP | 10 MB | 1600 px + 400 px | no | `user:read` |

- **Who sees a file** (F3): the uploader; anyone if public; whoever the owning feature's
  `FileAccessPolicy` allows; staff with the permission above. Anything else is a 404.
- **Never accepted** (F5): SVG, HTML, Office files, archives, executables, anything the bytes
  do not identify as an allowed type, whatever its name.
- **Images** (F6): rotated upright from EXIF, every byte of metadata dropped (GPS included),
  re-encoded as JPEG. Headers claiming over 120 MP are refused before decoding; big photos are
  decoded subsampled; at most two images are processed at once.
- **Scanning** (F7): every upload, before anything else. Infected = 422 `FILE_INFECTED`, nothing
  stored, audited `file.upload_infected`. Scanner down = stored as `PENDING_SCAN`, scanned by
  the job; infected then = deleted and audited `file.infected`.
- **Limits** (F10, runtime settings): `FILE_UPLOADS_PER_USER_PER_HOUR` 30,
  `FILE_STORAGE_MB_PER_USER` 200 (checked under a per-person lock), and
  `RATE_LIMIT_FILE_UPLOADS_PER_IP_PER_HOUR` 60.
- **Content responses**: `X-Content-Type-Options: nosniff`, a sandboxing CSP, `private, 5 min`
  caching for signed links and `public, 1 day` for public files.

## For feature developers: the contract

```java
fileAttachments.attach(fileId, userId, FilePurpose.KYC_DOCUMENT, "KYC_APPLICATION", applicationId);
fileAttachments.setPublic(photoId, true);            // listing published
fileAttachments.retainUntil(documentId, closedAt.plus(retention));
fileAttachments.release(oldPhotoId);                 // replaced: deleted
fileAttachments.linksForCurrentUser(fileId);         // for your own responses
```

Register a `FileAccessPolicy` bean to let others read your purpose's files (deny by default).

## Data model (V10)

- `files`: owner, purpose, status (`STORING → READY | PENDING_SCAN → READY`), content type,
  stored bytes, SHA-256 of the upload, dimensions, store and random key
  (`profile-photo/2026/11/<uuid>/main|thumb`), sealed or not, public, what it is attached to,
  `retain_until`, soft delete and `purged_at`.
- `users.photo_file_id`; permission `file:read-sensitive` (super admin, verification officer).

## Background job (every 10 min, ShedLock)

Deletes unattached uploads after 24 h, files past `retain_until`, and rows stuck in `STORING`
for an hour; scans `PENDING_SCAN` files; then purges the bytes of deleted files.

## Configuration

| Variable | Prod | Dev / tests |
|---|---|---|
| `FILE_ENCRYPTION_KEY` | required, **back it up** | built-in fallback |
| `STORAGE_STORE` | `S3` (LOCAL refused) | `LOCAL` (`./var/files`) |
| `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY` | see [the S3 runbook](../runbooks/files-s3.md) | — |
| `ANTIVIRUS_PROVIDER` | `CLAMAV` (DEV refused); the `clamav` container | `DEV` (knows only EICAR) |

## Concepts used here

- **Magic numbers**: a file type is decided by its first bytes, not its name or claimed type.
- **Decompression bomb**: a tiny file that decodes to gigabytes of pixels; read the size first.
- **Capability URL**: the link is the permission, so it is signed, short-lived and bound to one
  file and one variant; a forwarded link dies within minutes.
- **Key derivation**: one master key, two purposes (sealing, signing) through a derived key.
- **Row first, bytes second**: a crash leaves a row the job can clean, never orphaned bytes.
- **Mutation check**: the signature check was disabled once; a forged link was served, and the
  test failed.
