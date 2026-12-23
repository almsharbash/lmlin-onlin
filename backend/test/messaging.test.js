import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import pg from 'pg';
import { SignJWT } from 'jose';
import { randomUUID } from 'node:crypto';
import { buildServer } from '../src/server.js';

const { Pool } = pg;
const secret = 'lm-line-ci-test-secret-which-is-long-enough-32-bytes';
let pool;
let app;
let tokenA;
let tokenB;
let userA;
let userB;

before(async () => {
  assert.ok(process.env.DATABASE_URL, 'DATABASE_URL is required for integration tests');
  pool = new Pool({ connectionString: process.env.DATABASE_URL });
  const initialMigration = await readFile(new URL('../db/migrations/001_initial.sql', import.meta.url), 'utf8');
  const profileMigration = await readFile(new URL('../db/migrations/002_user_profiles.sql', import.meta.url), 'utf8');
  await pool.query(initialMigration);
  await pool.query(profileMigration);
  app = await buildServer({ pool, secret });
  userA = randomUUID();
  userB = randomUUID();
  await pool.query('INSERT INTO app_users (id) VALUES ($1), ($2)', [userA, userB]);
  const makeToken = (sub) => new SignJWT({}).setProtectedHeader({ alg: 'HS256' })
    .setSubject(sub).setIssuedAt().setExpirationTime('5m')
    .sign(new TextEncoder().encode(secret));
  tokenA = await makeToken(userA);
  tokenB = await makeToken(userB);
});

after(async () => {
  if (app) await app.close();
});

test('health is public and readiness checks PostgreSQL', async () => {
  const health = await app.inject({ method: 'GET', url: '/health' });
  assert.equal(health.statusCode, 200);
  const ready = await app.inject({ method: 'GET', url: '/ready' });
  assert.equal(ready.statusCode, 200);
});

test('rejects missing and invalid access tokens', async () => {
  const missing = await app.inject({ method: 'GET', url: '/api/v1/conversations' });
  assert.equal(missing.statusCode, 401);
  const invalid = await app.inject({ method: 'GET', url: '/api/v1/conversations', headers: { authorization: 'Bearer invalid' } });
  assert.equal(invalid.statusCode, 401);
  const malformedSubject = await new SignJWT({}).setProtectedHeader({ alg: 'HS256' })
    .setSubject('not-a-uuid').setExpirationTime('5m').sign(new TextEncoder().encode(secret));
  const malformed = await app.inject({
    method: 'GET', url: '/api/v1/conversations',
    headers: { authorization: `Bearer ${malformedSubject}` }
  });
  assert.equal(malformed.statusCode, 401);
});

test('authenticated users can read and update only their own profile', async () => {
  const initial = await app.inject({
    method: 'GET', url: '/api/v1/me',
    headers: { authorization: `Bearer ${tokenA}` }
  });
  assert.equal(initial.statusCode, 200);
  assert.equal(initial.json().profile.id, userA);
  assert.equal(initial.json().profile.displayName, '');
  assert.equal(initial.json().profile.about, '');

  const updated = await app.inject({
    method: 'PATCH', url: '/api/v1/me',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { displayName: 'Yaser', about: 'Hello from LM Line' }
  });
  assert.equal(updated.statusCode, 200);
  assert.equal(updated.json().profile.displayName, 'Yaser');
  assert.equal(updated.json().profile.about, 'Hello from LM Line');

  const other = await app.inject({
    method: 'GET', url: '/api/v1/me',
    headers: { authorization: `Bearer ${tokenB}` }
  });
  assert.equal(other.statusCode, 200);
  assert.equal(other.json().profile.id, userB);
  assert.equal(other.json().profile.displayName, '');
});

test('profile update rejects unknown fields and overlong values', async () => {
  const unknown = await app.inject({
    method: 'PATCH', url: '/api/v1/me',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { role: 'admin' }
  });
  assert.equal(unknown.statusCode, 400);
  assert.equal(unknown.json().error.code, 'INVALID_FIELDS');

  const tooLong = await app.inject({
    method: 'PATCH', url: '/api/v1/me',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { displayName: 'x'.repeat(61) }
  });
  assert.equal(tooLong.statusCode, 400);
  assert.equal(tooLong.json().error.code, 'INVALID_PROFILE');
});

test('conversation creation rejects members without an existing account', async () => {
  const response = await app.inject({
    method: 'POST', url: '/api/v1/conversations',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { id: randomUUID(), kind: 'direct', memberIds: [randomUUID()] }
  });
  assert.equal(response.statusCode, 404);
  assert.equal(response.json().error.code, 'MEMBER_NOT_FOUND');
});

test('direct conversations require exactly two distinct members', async () => {
  const response = await app.inject({
    method: 'POST', url: '/api/v1/conversations',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { id: randomUUID(), kind: 'direct', memberIds: [userA] }
  });
  assert.equal(response.statusCode, 400);
  assert.equal(response.json().error.code, 'INVALID_MEMBERS');
});

test('two members can exchange persisted messages and retries do not duplicate', async () => {
  const conversationId = randomUUID();
  const created = await app.inject({
    method: 'POST', url: '/api/v1/conversations',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { id: conversationId, kind: 'direct', memberIds: [userB] }
  });
  assert.equal(created.statusCode, 201);

  const duplicateDirect = await app.inject({
    method: 'POST', url: '/api/v1/conversations',
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { id: randomUUID(), kind: 'direct', memberIds: [userB] }
  });
  assert.equal(duplicateDirect.statusCode, 200);
  assert.equal(duplicateDirect.json().id, conversationId);

  const clientMessageId = randomUUID();
  const send = () => app.inject({
    method: 'POST', url: `/api/v1/conversations/${conversationId}/messages`,
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { clientMessageId, body: 'Hello from integration test' }
  });
  const first = await send();
  const retry = await send();
  assert.equal(first.statusCode, 201);
  assert.equal(retry.statusCode, 201);
  assert.equal(first.json().id, retry.json().id);

  const conflictingRetry = await app.inject({
    method: 'POST', url: `/api/v1/conversations/${conversationId}/messages`,
    headers: { authorization: `Bearer ${tokenA}` },
    payload: { clientMessageId, body: 'Different content using the same id' }
  });
  assert.equal(conflictingRetry.statusCode, 409);
  assert.equal(conflictingRetry.json().error.code, 'IDEMPOTENCY_CONFLICT');

  const history = await app.inject({
    method: 'GET', url: `/api/v1/conversations/${conversationId}/messages`,
    headers: { authorization: `Bearer ${tokenB}` }
  });
  assert.equal(history.statusCode, 200);
  assert.equal(history.json().items.length, 1);
  assert.equal(history.json().items[0].body, 'Hello from integration test');

  const outsiderToken = await new SignJWT({}).setProtectedHeader({ alg: 'HS256' })
    .setSubject(randomUUID()).setExpirationTime('5m')
    .sign(new TextEncoder().encode(secret));
  const outsider = await app.inject({
    method: 'GET', url: `/api/v1/conversations/${conversationId}/messages`,
    headers: { authorization: `Bearer ${outsiderToken}` }
  });
  assert.equal(outsider.statusCode, 404);
});
