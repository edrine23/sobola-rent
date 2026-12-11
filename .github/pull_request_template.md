## What and why
<!-- One or two sentences. Link the milestone, e.g. "M3 Identity A (backend/plan.md)". -->

## Changes
-

## How to test
<!-- For API changes: import the Postman files below, run "Login" first, then the folder. -->
- Postman: `backend/postman/collections/<file>.postman_collection.json`
  with environment `backend/postman/sobola-rent.local.postman_environment.json`

## Checklist
- [ ] `./mvnw spotless:apply verify` is green locally (or CI is green)
- [ ] New or changed endpoints have `@PreAuthorize` or are declared public
- [ ] Migrations are new files (no merged migration edited) and work with the previous release
- [ ] `docs/features/<module>.md` updated
- [ ] Postman collection created or updated for every new or changed endpoint
- [ ] `backend/plan.md` milestone checklist updated
