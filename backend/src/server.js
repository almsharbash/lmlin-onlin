import { callRoutes } from './calls.js';
import { onlineRoutes } from './online.js';
import Fastify from 'fastify';
import websocket from '@fastify/websocket';
import pg from 'pg';
import { jwtVerify } from 'jose';
import { randomUUID } from 'node:crypto';

const { Pool } = pg;
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export async function buildServer({ pool, secret, logger = false } = {}) {
  if (!pool) throw new Error('A PostgreSQL pool is required');
  if (!secret || Buffer.byteLength(secret) < 32) throw new Error('JWT_SECRET must contain at least 32 bytes');
  const app = Fastify({ logger, bodyLimit: 32 * 1024 });
  const listeners = new Map();
  await app.register(websocket);
  app.decorateRequest('userId', null);

  app.addHook('preHandler', async (request, reply) => {
    if (request.url === '/health' || request.url === '/ready' || request.url.startsWith('/auth/') || request.url.startsWith('/call/')) return;
    const value = request.headers.authorization;
    if (!value?.startsWith('Bearer ')) return reply.code(401).send({ error: { code: 'UNAUTHORIZED', message: 'Bearer token required' } });
    try {
      const { payload } = await jwtVerify(value.slice(7), new TextEncoder().encode(secret), { algorithms: ['HS256'] });
      if (typeof payload.sub !== 'string' || !UUID_RE.test(payload.sub)) throw new Error('Invalid subject');
      request.userId = payload.sub;
    } catch {
      return reply.code(401).send({ error: { code: 'INVALID_TOKEN', message: 'Token is invalid or expired' } });
    }
  });

  app.get('/health', async () => ({ status: 'ok', service: 'lm-line-api' }));
  app.get('/ready', async (_request, reply) => {
    try { await pool.query('SELECT 1'); return { status: 'ready' }; }
    catch { return reply.code(503).send({ status: 'not_ready' }); }
  });

  app.get('/api/v1/me', async (request, reply) => {
    const result = await pool.query(
      `SELECT id, display_name AS "displayName", about,
              created_at AS "createdAt", updated_at AS "updatedAt"
         FROM app_users WHERE id=$1`,
      [request.userId]
    );
    if (!result.rowCount) return reply.code(404).send({ error: { code: 'ACCOUNT_NOT_FOUND', message: 'Account does not exist' } });
    return { profile: result.rows[0] };
  });

  app.patch('/api/v1/me', async (request, reply) => {
    const body = request.body;
    if (!body || typeof body !== 'object' || Array.isArray(body)) {
      return reply.code(400).send({ error: { code: 'INVALID_INPUT', message: 'A profile object is required' } });
    }
    const keys = Object.keys(body);
    if (!keys.length || keys.some(key => !['displayName', 'about'].includes(key))) {
      return reply.code(400).send({ error: { code: 'INVALID_FIELDS', message: 'Only displayName and about can be updated' } });
    }
    const displayName = body.displayName;
    const about = body.about;
    if ((Object.hasOwn(body, 'displayName') &&
          (typeof displayName !== 'string' || displayName.trim().length > 60)) ||
        (Object.hasOwn(body, 'about') &&
          (typeof about !== 'string' || about.length > 280))) {
      return reply.code(400).send({ error: { code: 'INVALID_PROFILE', message: 'Display name must be at most 60 characters and about at most 280 characters' } });
    }

    const result = await pool.query(
      `UPDATE app_users
          SET display_name = CASE WHEN $2::boolean THEN $3 ELSE display_name END,
              about = CASE WHEN $4::boolean THEN $5 ELSE about END,
              updated_at = now()
        WHERE id = $1
        RETURNING id, display_name AS "displayName", about,
                  created_at AS "createdAt", updated_at AS "updatedAt"`,
      [request.userId, Object.hasOwn(body, 'displayName'), displayName?.trim() ?? '',
       Object.hasOwn(body, 'about'), about ?? '']
    );
    if (!result.rowCount) return reply.code(404).send({ error: { code: 'ACCOUNT_NOT_FOUND', message: 'Account does not exist' } });
    return { profile: result.rows[0] };
  });

  app.get('/api/v1/conversations', async (request) => {
    const result = await pool.query(
      `SELECT c.id, c.kind, c.title, c.created_at AS "createdAt"
         FROM conversations c JOIN conversation_members m ON m.conversation_id = c.id
        WHERE m.user_id = $1 ORDER BY c.created_at DESC LIMIT 100`, [request.userId]);
    return { items: result.rows };
  });

  app.post('/api/v1/conversations', async (request, reply) => {
    const { id, kind = 'direct', title = null, memberIds = [] } = request.body ?? {};
    if (typeof id !== 'string' || !UUID_RE.test(id) || !['direct', 'group'].includes(kind) ||
        !Array.isArray(memberIds) || memberIds.length > 99 ||
        memberIds.some(value => typeof value !== 'string' || !UUID_RE.test(value)) ||
        (title !== null && (typeof title !== 'string' || title.length > 120))) {
      return reply.code(400).send({ error: { code: 'INVALID_INPUT', message: 'Invalid conversation data' } });
    }

    const members = [...new Set([request.userId, ...memberIds])];
    if (kind === 'direct' && members.length !== 2) {
      return reply.code(400).send({ error: { code: 'INVALID_MEMBERS', message: 'A direct conversation must contain exactly two distinct users' } });
    }
    if (kind === 'group' && members.length < 2) {
      return reply.code(400).send({ error: { code: 'INVALID_MEMBERS', message: 'A group must contain at least two distinct users' } });
    }

    const client = await pool.connect();
    try {
      await client.query('BEGIN');
      // Only the authenticated identity may be provisioned here. Other members
      // must already exist through the trusted account-provisioning flow.
      await client.query('INSERT INTO app_users (id) VALUES ($1) ON CONFLICT DO NOTHING', [request.userId]);
      const existing = await client.query(
        'SELECT id FROM app_users WHERE id = ANY($1::uuid[])',
        [members]
      );
      if (existing.rowCount !== members.length) {
        await client.query('ROLLBACK');
        return reply.code(404).send({ error: { code: 'MEMBER_NOT_FOUND', message: 'One or more members do not have an existing account' } });
      }

      if (kind === 'direct') {
        // Serialize creation for this exact pair so simultaneous requests cannot
        // create two direct conversations for the same users.
        const pairKey = [...members].sort().join(':');
        await client.query('SELECT pg_advisory_xact_lock(hashtext($1))', [`direct:${pairKey}`]);
        const existingDirect = await client.query(
          `SELECT c.id, c.kind, c.title
             FROM conversations c
            WHERE c.kind = 'direct'
              AND (SELECT count(*) FROM conversation_members cm
                    WHERE cm.conversation_id = c.id) = 2
              AND (SELECT count(*) FROM conversation_members cm
                    WHERE cm.conversation_id = c.id
                      AND cm.user_id = ANY($1::uuid[])) = 2
            ORDER BY c.created_at ASC
            LIMIT 1`,
          [members]
        );
        if (existingDirect.rowCount) {
          await client.query('COMMIT');
          return reply.code(200).send(existingDirect.rows[0]);
        }
      }

      const result = await client.query(
        'INSERT INTO conversations (id, kind, title, created_by) VALUES ($1,$2,$3,$4) RETURNING id, kind, title',
        [id, kind, title, request.userId]);
      for (const userId of members) {
        await client.query(
          'INSERT INTO conversation_members (conversation_id, user_id, role) VALUES ($1,$2,$3)',
          [id, userId, userId === request.userId ? 'owner' : 'member']);
      }
      await client.query('COMMIT');
      return reply.code(201).send(result.rows[0]);
    } catch (error) {
      await client.query('ROLLBACK');
      if (error.code === '23505') return reply.code(409).send({ error: { code: 'ALREADY_EXISTS', message: 'Conversation already exists' } });
      throw error;
    } finally { client.release(); }
  });

  app.get('/api/v1/conversations/:id/messages', async (request, reply) => {
    const membership = await pool.query(
      'SELECT 1 FROM conversation_members WHERE conversation_id=$1 AND user_id=$2',
      [request.params.id, request.userId]);
    if (!membership.rowCount) return reply.code(404).send({ error: { code: 'NOT_FOUND', message: 'Conversation not found' } });
    const limit = Math.min(Math.max(Number(request.query.limit) || 50, 1), 100);
    const result = await pool.query(
      `SELECT id, conversation_id AS "conversationId", sender_id AS "senderId",
              client_message_id AS "clientMessageId", kind, body, created_at AS "createdAt"
         FROM messages WHERE conversation_id=$1 ORDER BY created_at DESC, id DESC LIMIT $2`,
      [request.params.id, limit]);
    return { items: result.rows.reverse() };
  });

  app.post('/api/v1/conversations/:id/messages', async (request, reply) => {
    const { clientMessageId, body } = request.body ?? {};
    if (typeof clientMessageId !== 'string' || !UUID_RE.test(clientMessageId) ||
        typeof body !== 'string' || !body.trim() || body.length > 10000) {
      return reply.code(400).send({ error: { code: 'INVALID_INPUT', message: 'A UUID clientMessageId and message body (1-10000 characters) are required' } });
    }
    const client = await pool.connect();
    try {
      await client.query('BEGIN');
      const member = await client.query(
        'SELECT 1 FROM conversation_members WHERE conversation_id=$1 AND user_id=$2 FOR SHARE',
        [request.params.id, request.userId]);
      if (!member.rowCount) {
        await client.query('ROLLBACK');
        return reply.code(404).send({ error: { code: 'NOT_FOUND', message: 'Conversation not found' } });
      }
      const result = await client.query(
        `INSERT INTO messages (id, conversation_id, sender_id, client_message_id, body)
         VALUES ($1,$2,$3,$4,$5)
         ON CONFLICT (conversation_id, sender_id, client_message_id)
         DO UPDATE SET client_message_id = EXCLUDED.client_message_id
         WHERE messages.body = EXCLUDED.body
         RETURNING id, conversation_id AS "conversationId", sender_id AS "senderId",
                   client_message_id AS "clientMessageId", kind, body, created_at AS "createdAt"`,
        [randomUUID(), request.params.id, request.userId, clientMessageId, body.trim()]);
      if (!result.rowCount) {
        await client.query('ROLLBACK');
        return reply.code(409).send({
          error: { code: 'IDEMPOTENCY_CONFLICT', message: 'This clientMessageId was already used with different message content' }
        });
      }
      await client.query('COMMIT');
      const message = result.rows[0];
      for (const socket of listeners.get(request.params.id) ?? []) {
        if (socket.readyState === 1) socket.send(JSON.stringify({ type: 'message.created', data: message }));
      }
      return reply.code(201).send(message);
    } catch (error) {
      await client.query('ROLLBACK');
      throw error;
    } finally { client.release(); }
  });

  app.get('/api/v1/realtime', { websocket: true }, (socket, request) => {
    let closed = false;
    socket.on('close', () => {
      closed = true;
      for (const [conversationId, set] of listeners) {
        set.delete(socket);
        if (set.size === 0) listeners.delete(conversationId);
      }
    });

    const token = request.headers.authorization?.replace(/^Bearer /, '');
    if (!token) { socket.close(4401, 'Unauthorized'); return; }
    jwtVerify(token, new TextEncoder().encode(secret), { algorithms: ['HS256'] })
      .then(async ({ payload }) => {
        if (typeof payload.sub !== 'string' || !UUID_RE.test(payload.sub)) throw new Error('Invalid subject');
        const rows = await pool.query('SELECT conversation_id FROM conversation_members WHERE user_id=$1', [payload.sub]);
        if (closed) return;
        for (const row of rows.rows) {
          const set = listeners.get(row.conversation_id) ?? new Set();
          set.add(socket); listeners.set(row.conversation_id, set);
        }
      })
      .catch(() => { if (!closed) socket.close(4401, 'Unauthorized'); });
  });

  onlineRoutes(app, pool, secret);
  callRoutes(app, pool);

  app.addHook('onClose', async () => { if (pool.end) await pool.end(); });
  return app;
}

if (process.argv[1] && import.meta.url === new URL(`file://${process.argv[1]}`).href) {
  const pool = new Pool({ connectionString: process.env.DATABASE_URL });
  const app = await buildServer({ pool, secret: process.env.JWT_SECRET, logger: true });
  const address = await app.listen({ host: process.env.HOST ?? '0.0.0.0', port: Number(process.env.PORT ?? 8080) });
  app.log.info(`LM Line API listening at ${address}`);
}
