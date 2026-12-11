# Postman

Every finished milestone that adds or changes endpoints ships a collection here, so each feature
can be imported and tried by hand.

```
postman/
├── sobola-rent.local.postman_environment.json   one environment for every collection
├── collections/M<NN>-<module>.postman_collection.json
└── validate.mjs                                  shape check, run by CI
```

## Import and run
1. Postman: **Import**, then pick the environment file and the collection(s) you want.
2. Pick **Sobola Rent - local** as the environment (top-right). Fill in `memberPassword` and
   `staffPassword` in its *current value* (they are committed empty on purpose).
3. Start the backend: `docker compose up -d`, then
   `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev` in `backend/`.
4. In each collection, run **Auth / Login** (member or staff) first. Its test script saves
   `accessToken`, `refreshToken` and `userId` into the environment. Every other request uses
   the collection-level `Bearer {{accessToken}}`.
5. Run a whole folder with the **Collection Runner**, or request by request.

## Rules (checked by `node postman/validate.mjs`)
- File name `M<NN>-<module>.postman_collection.json`, `info.name` `M<NN> <Module>`, v2.1 schema.
- Folders by actor: `Auth`, `Public`, `Me`, `Admin`.
- URLs start with `{{baseUrl}}` (API) or `{{hostUrl}}` (actuator).
- Collection-level auth `Bearer {{accessToken}}`; public requests set `noauth`.
- Every request has at least one `pm.test`.
- Money endpoints send `Idempotency-Key: {{$guid}}`.
- No real tokens or passwords in committed files.

The agent's step-by-step for building a collection is in
`backend/.claude/skills/postman-collection/SKILL.md`.
