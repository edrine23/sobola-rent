# Files (M6)

Documents and photos: checked, cleaned, stored privately, shown through short-lived links.
Module `com.sobolarent.files` (depends on `platform` only), with the technical parts in
`platform.storage`, `platform.antivirus` and `platform.media`. Migrations
`V012__files_storage.sql` and `V013__identity_profile_photo.sql`.

## For client developers: three steps

1. **Upload**: `POST /api/v1/files`, `multipart/form-data`, a `file` part and a `purpose` field.
   The answer (201) is final: the file was already scanned and checked.
2. **Use it**: send the returned `id` in the next form, for example `PUT /api/v1/me/photo {"fileId"}`.
   An upload never used within 24 hours is deleted.
3. **Show it**: `links.url` and `links.thumbnailUrl` work directly in `<img src>` (prefix the API
   origin). Private links last **5 minutes**: when one answers 403 `FILE_LINK_EXPIRED`, fetch
   `GET /api/v1/files/{id}` (or `/me`) again for fresh links. Public links never expire.

```json
{ "id": "…", "purpose": "PROFILE_PHOTO", "status": "READY", "contentType": "image/jpeg",
  "sizeBytes": 183422, "width": 1600, "height": 1200, "originalName": "me.jpg", "attached": false,
  "createdAt": "…",
  "links": { "url": "/api/v1/files/…/content?v=main&exp=…&sig=…",
             "thumbnailUrl": "/api/v1/files/…/content?v=thumb&exp=…&sig=…", "expiresAt": "…" } }
```

`status: PENDING_SCAN` (no `links`) means the virus scanner was busy: show "processing" and ask
again in a minute. Mobile: convert HEIC to JPEG before uploading (the iOS picker can).

## Endpoints

| Endpoint | Who | Answers |
|---|---|---|
| `POST /api/v1/files` | signed in | 201 file + links |
| `GET /api/v1/files/{id}` | signed in, may see it | the file and fresh links; not allowed = 404 |
| `DELETE /api/v1/files/{id}` | the uploader | 204; 409 `FILE_IN_USE` while a record uses it |
| `GET /api/v1/files/{id}/content?v=main\|thumb&exp&sig` | **public**: the signature (or a public file) is the permission | the bytes |
| `PUT /api/v1/me/photo` | signed in | the photo's links; body `{"fileId"}` |
| `DELETE /api/v1/me/photo` | signed in | 204; idempotent |

`GET /api/v1/me` gains `photo` (`url`, `thumbnailUrl`, `expiresAt`), null when there is none.

## Purposes and rules

| Purpose | Types (from the bytes) | Max | Images kept at | Sealed | Staff need |
|---|---|---|---|---|---|
| `KYC_DOCUMENT` | PDF, JPEG, PNG | 15 MB | 2400 px + 400 px | yes | `file:read-sensitive` (audited) |
| `LANDLORD_DOCUMENT` | PDF, JPEG, PNG | 15 MB | 2400 px + 400 px | yes | `file:read-sensitive` (audited) |
| `LISTING_PHOTO` | JPEG, PNG, WebP | 10 MB | 1600 px + 400 px | no | `user:read` |
| `MAINTENANCE_PHOTO` | JPEG, PNG, WebP | 10 MB | 1600 px + 400 px | no | `user:read` |
| `PROFILE_PHOTO` | JPEG, PNG, WebP | 10 MB | 1600 px + 400 px | no | `user:read` |

- **Who sees a file**: the uploader; anyone if it is public; whoever the owning module's
  `FileAccessPolicy` allows; staff with the permission above. Anything else is a 404.
- **Never accepted**: SVG, HTML, Office files, archives, executables, anything the bytes do not
  identify as an allowed type, whatever its name. Requests over 16 MB are refused before any of our
  code runs (413 `PAYLOAD_TOO_LARGE`).
- **Images**: rotated upright from EXIF, every byte of metadata dropped (GPS included),
  re-encoded as JPEG. Headers claiming over 120 megapixels are refused before decoding; big photos
  are decoded subsampled; at most two images are processed at once.
- **Scanning**: every upload, before anything else. Infected = 422 `FILE_INFECTED`, nothing
  stored, audited `file.upload_infected`. Scanner down = stored as `PENDING_SCAN` and scanned by
  the job; infected then = deleted and audited `file.infected`.
- **Sealing**: identity and landlord documents are encrypted (AES-256-GCM) by the app before they
  reach the store, bound to the file id and variant.
- **Limits** (runtime settings): `FILES_UPLOADS_PER_USER_PER_HOUR` 30, `FILES_STORAGE_MB_PER_USER`
  200 (checked under a per-person advisory lock) and `FILES_UPLOADS_PER_IP_PER_HOUR` 60.
- **Content responses**: `X-Content-Type-Options: nosniff`, a sandboxing Content-Security-Policy,
  `private, 5 min` caching for signed links and `public, 1 day` for public files.
- **Profile photo**: only your own READY upload with purpose `PROFILE_PHOTO`; the previous photo is
  deleted in the same transaction.

## Using files from another module

```java
filesApi.attach(fileId, userId, FilePurpose.KYC_DOCUMENT, "KYC_APPLICATION", applicationId);
filesApi.setPublic(photoId, true);            // listing published
filesApi.retainUntil(documentId, closedAt.plus(retention));
filesApi.release(oldPhotoId);                 // replaced: deleted
filesApi.linksForCurrentUser(fileId);         // for your own responses
```

Every method joins the caller's transaction. To let others read your purpose's files, register a
`FileAccessPolicy` bean for it (deny by default). `identity` uses `FilesApi` for the profile
photo, and `verification` for identity documents (M7, with a `FileAccessPolicy` that lets the
officer holding a claim open its photos); `landlords`, `listings` and `maintenance` will do the same.

## Configuration

| Variable | Prod | Dev / tests |
|---|---|---|
| `FILE_ENCRYPTION_KEY` | required, **back it up** | built-in fallback |
| `STORAGE_STORE` | `S3` (LOCAL refused) | `LOCAL` (`./var/files`; tests `target/test-files`) |
| `S3_BUCKET`, `S3_ACCESS_KEY_ID`, `S3_SECRET_ACCESS_KEY` | see [the S3 runbook](../runbooks/files-s3.md) | — |
| `ANTIVIRUS_PROVIDER` | `CLAMAV` (DEV refused); the `clamav` container | `DEV` (knows only EICAR) |

`app.files.link-ttl` (5 minutes, 30 s to 1 h). `app.files.jobs.maintenance-cron` (every 10 min;
`-` in tests).

## Data model

- `stored_file` (`V012`): owner, purpose, status (`STORING → READY | PENDING_SCAN → READY`),
  content type, stored bytes, SHA-256 of the upload, dimensions, store and random key
  (`profile-photo/2026/12/<uuid>/main|thumb`), sealed or not, public, what it is attached to,
  `retain_until`, `deleted_at` and `purged_at`. Deleted rows stay as history.
- `user_account.photo_file_id` (`V013`, identity's table).
- Permission `file:read-sensitive`: SUPER_ADMIN and VERIFICATION_OFFICER.

## Background job (every 10 min, ShedLock)

`MaintainFiles` deletes unattached uploads after 24 h, files past `retain_until`, and rows stuck in
`STORING` for an hour; scans `PENDING_SCAN` files; then purges the bytes of deleted files. Each
step uses short transactions and never holds one while talking to the scanner or the store.

## Code map

| Where | What |
|---|---|
| `files/FilesApi`, `FilePurpose`, `FileLinks`, `FileAccessPolicy` | what other modules use |
| `files/application/UploadFile` | scan, type, size, images, quota, row, bytes |
| `files/application/ViewFile`, `DeleteFile`, `ReadFileContent` | details, removal, the bytes behind a link |
| `files/application/FileAccess`, `FileCrypto` | who may see what; sealing and link signing |
| `files/application/MaintainFiles`, `config/FilesJobs` | the clean-up job |
| `platform/storage` | `ObjectStore`: LOCAL and S3 |
| `platform/antivirus` | `MalwareScanner`: DEV (EICAR only) and ClamAV (INSTREAM over TCP) |
| `platform/media` | `FileType` (magic numbers), `ImageProcessor`, EXIF orientation |
| `identity/application/ChangeProfilePhoto`, `RemoveProfilePhoto` | the profile photo |

## Before the first deploy (your actions)

- Generate `FILE_ENCRYPTION_KEY` (`openssl rand -base64 32`) and store a copy somewhere safe:
  without it sealed documents can never be opened again.
- Create the private bucket and its access, following [the S3 runbook](../runbooks/files-s3.md).
- The `clamav` container is already in `deploy/compose.prod.yml`; it needs about 1.5 GB of memory.

## Concepts used here

- **Magic numbers**: a file type is decided by its first bytes, not its name or claimed type.
- **Decompression bomb**: a tiny file that decodes to gigabytes of pixels; read the size first.
- **Capability URL**: the link is the permission, so it is signed, short-lived and bound to one
  file and one variant; a forwarded link dies within minutes.
- **Key derivation**: one master key, two jobs (sealing, signing) through a derived key.
- **Row first, bytes second**: a crash leaves a row the job can clean, never orphaned bytes.
