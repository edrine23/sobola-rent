---
name: postman-collection
description: Create or update the Postman collection for a finished milestone or any change to REST endpoints in the Sobola Rent backend. Use when a milestone's code is done, when controllers under */web/ were added or changed, or when the user asks for a Postman collection.
---

# Build the milestone's Postman collection

Goal: the user imports one file, runs **Login**, then exercises every endpoint the milestone
added, with assertions that show it works.

## 1. Find the endpoints
- Read every `*Controller.java` in the module's `web/` package (and any other module the
  milestone touched). For each handler, note: HTTP method, full path (prefix `/api/v1`),
  `@PreAuthorize` (decides the folder and which login to use), request record (fields and
  validation annotations), response record and status code, special headers
  (`Idempotency-Key`), and the error codes the use case can raise.
- Cross-check against the milestone's endpoint list in `backend/plan.md`. Every endpoint in that
  list must be in the collection.

## 2. Write the file
- Path: `backend/postman/collections/M<NN>-<module>.postman_collection.json` (NN = milestone, two
  digits). If it exists, update it in place: keep request names and ids stable so the user's
  re-import replaces instead of duplicating.
- `info.name` = `M<NN> <Module>`, `info.schema` = v2.1.0, `info.description` = what the milestone
  does plus "run Auth / Login first".
- Collection-level `auth`: bearer `{{accessToken}}`. Public requests set `"auth": {"type": "noauth"}`.
- Folders: `Auth` (login/refresh/logout), `Public`, `Me`, `Admin`. Nested folders per resource if
  a folder passes ~10 requests.
- URLs: `{{baseUrl}}/...` for the API, `{{hostUrl}}/actuator/...` for actuator. Path ids are
  variables (`{{userId}}`, `{{paymentId}}`) saved by an earlier request's test script.
- Bodies: realistic Ugandan sample data (`+2567XXXXXXXX` phones, UGX amounts as integers,
  Africa/Kampala dates). Never real people's data.
- Headers: `Content-Type: application/json` for bodies; `Idempotency-Key: {{$guid}}` on every
  money endpoint.
- Every request gets a `test` script with at least:
  - `pm.test('<status> <reason>', () => pm.response.to.have.status(<code>));`
  - a check on one key response field;
  - for create/login requests: `pm.environment.set('<var>', pm.response.json().<field>);`
- Add the important unhappy paths as separate requests named `... (401 without token)`,
  `... (403 member on admin)`, `... (409 duplicate)`, `... (422 invalid)` asserting the status and
  `pm.response.json().code`.
- Order requests so the folder runs top to bottom in the Collection Runner without manual edits.

## 3. Environment
- New variables go into `backend/postman/sobola-rent.local.postman_environment.json` with an empty
  or safe default value. Tokens and passwords are always committed empty, type `secret`.

## 4. Check
- From `backend/`: `node postman/validate.mjs` must print `ok` for the file.
- If the app can run locally, run it (`docker compose up -d`,
  `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`) and execute the collection with
  `npx newman run postman/collections/<file> -e postman/sobola-rent.local.postman_environment.json --env-var memberPassword=...`.
  Report the pass/fail counts honestly; if it could not be run, say so.

## 5. Hand-off
- Tick the Postman box for the milestone in `backend/plan.md`.
- In the PR description (or your final message) give the import steps: the two file paths, which
  login to run first, and which env variables to fill in.
