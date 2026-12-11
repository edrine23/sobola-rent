// Checks every Postman file under backend/postman before it reaches the user.
// Run from backend/:  node postman/validate.mjs     (CI runs it in the "postman" job)
import { readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';

const ROOT = new URL('.', import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, '$1');
const SCHEMA = 'https://schema.getpostman.com/json/collection/v2.1.0/collection.json';
const NAME = /^M\d{2}-[a-z0-9-]+\.postman_collection\.json$/;
const errors = [];
const fail = (file, msg) => errors.push(`${file}: ${msg}`);

function load(file) {
  try {
    return JSON.parse(readFileSync(file, 'utf8'));
  } catch (e) {
    fail(file, `not valid JSON (${e.message})`);
    return null;
  }
}

function requests(items, trail = []) {
  return items.flatMap((it) =>
    it.item ? requests(it.item, [...trail, it.name]) : [{ ...it, path: [...trail, it.name].join(' / ') }],
  );
}

// Environment
const envFile = join(ROOT, 'sobola-rent.local.postman_environment.json');
const env = load(envFile);
if (env) {
  const keys = new Set((env.values ?? []).map((v) => v.key));
  for (const k of ['hostUrl', 'baseUrl', 'accessToken', 'refreshToken']) {
    if (!keys.has(k)) fail(envFile, `missing variable "${k}"`);
  }
  for (const v of env.values ?? []) {
    if (/(token|password)/i.test(v.key) && v.value) fail(envFile, `"${v.key}" must be committed empty`);
  }
}

// Collections
const dir = join(ROOT, 'collections');
for (const name of readdirSync(dir).filter((f) => f.endsWith('.json'))) {
  const file = join(dir, name);
  if (!NAME.test(name)) fail(file, 'name must look like M03-identity.postman_collection.json');
  const c = load(file);
  if (!c) continue;
  if (c.info?.schema !== SCHEMA) fail(file, 'info.schema must be the v2.1.0 collection schema');
  if (!/^M\d{2} /.test(c.info?.name ?? '')) fail(file, 'info.name must start with the milestone, e.g. "M03 Identity"');
  if (c.auth?.bearer?.[0]?.value !== '{{accessToken}}') fail(file, 'collection auth must be Bearer {{accessToken}}');
  const reqs = requests(c.item ?? []);
  if (reqs.length === 0) fail(file, 'has no requests');
  for (const r of reqs) {
    const raw = typeof r.request?.url === 'string' ? r.request.url : r.request?.url?.raw ?? '';
    if (!raw.startsWith('{{baseUrl}}') && !raw.startsWith('{{hostUrl}}')) {
      fail(file, `"${r.path}" URL must start with {{baseUrl}} or {{hostUrl}}`);
    }
    const tests = (r.event ?? []).filter((e) => e.listen === 'test').flatMap((e) => e.script?.exec ?? []);
    if (!tests.some((line) => line.includes('pm.test('))) fail(file, `"${r.path}" needs at least one pm.test`);
    if (/Bearer\s+eyJ|"eyJ[A-Za-z0-9_-]{10,}/.test(JSON.stringify(r))) fail(file, `"${r.path}" contains a real token`);
  }
  console.log(`ok  ${name} (${reqs.length} requests)`);
}

if (errors.length) {
  console.error(errors.map((e) => `::error::${e}`).join('\n'));
  process.exit(1);
}
