import { SignJWT } from 'jose';
import { randomUUID, randomBytes, scryptSync, timingSafeEqual } from 'node:crypto';

export function onlineRoutes(app, pool, secret) {
  const fail = (reply, code, message) => reply.code(code).send({ error: { message } });
  const hash = (p, salt) => scryptSync(p, salt, 32).toString('hex');
  const token = id => new SignJWT({}).setProtectedHeader({ alg: 'HS256' }).setSubject(id)
    .setExpirationTime('30d').sign(new TextEncoder().encode(secret));
  const creds = body => {
    const username = String(body?.username ?? '').trim().toLowerCase();
    const password = String(body?.password ?? '');
    return /^[a-z0-9_]{3,30}$/.test(username) && password.length >= 8 && password.length <= 200 ? { username, password } : null;
  };

  app.post('/auth/register', async (req, reply) => {
    const c = creds(req.body);
    if (!c) return fail(reply, 400, 'اسم المستخدم 3-30 (a-z 0-9 _) وكلمة المرور 8 أحرف على الأقل');
    const id = randomUUID(), salt = randomBytes(16).toString('hex');
    try {
      await pool.query(`WITH u AS (INSERT INTO app_users (id, display_name) VALUES ($1,$2) RETURNING id)
        INSERT INTO credentials (user_id, username, salt, hash) SELECT id,$2,$3,$4 FROM u`,
        [id, c.username, salt, hash(c.password, salt)]);
    } catch (e) { if (e.code === '23505') return fail(reply, 409, 'اسم المستخدم محجوز'); throw e; }
    return { id, token: await token(id) };
  });

  app.post('/auth/login', async (req, reply) => {
    const c = creds(req.body);
    const u = c && (await pool.query('SELECT * FROM credentials WHERE username=$1', [c.username])).rows[0];
    if (!u || !timingSafeEqual(Buffer.from(hash(c.password, u.salt)), Buffer.from(u.hash))) return fail(reply, 401, 'بيانات الدخول غير صحيحة');
    return { id: u.user_id, token: await token(u.user_id) };
  });

  const filesTable = () => pool.query(`CREATE TABLE IF NOT EXISTS files (id UUID PRIMARY KEY,
    conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE, data TEXT NOT NULL)`);
  const member = async (chat, user) => (await pool.query(
    'SELECT 1 FROM conversation_members WHERE conversation_id=$1 AND user_id=$2', [chat, user])).rowCount;

  app.post('/api/v2/chats/:id/files', { bodyLimit: 8 * 1024 * 1024 }, async (req, reply) => {
    const { name, mime, data, clientMessageId } = req.body ?? {};
    if (![name, mime, data, clientMessageId].every(v => typeof v === 'string' && v) ||
        name.length > 80 || mime.length > 100 || /[|]/.test(name + mime) || data.length > 7_000_000) return fail(reply, 400, 'ملف غير صالح');
    if (!await member(req.params.id, req.userId)) return fail(reply, 404, 'المحادثة غير موجودة');
    await filesTable();
    const fileId = randomUUID();
    await pool.query('INSERT INTO files (id,conversation_id,data) VALUES ($1,$2,$3)', [fileId, req.params.id, data]);
    await pool.query('INSERT INTO messages (id,conversation_id,sender_id,client_message_id,body) VALUES ($1,$2,$3,$4,$5)',
      [randomUUID(), req.params.id, req.userId, clientMessageId, `📎|${fileId}|${mime}|${name}`]);
    return { ok: true };
  });

  app.get('/api/v2/files/:fileId', async (req, reply) => {
    await filesTable();
    const f = (await pool.query(`SELECT f.data FROM files f JOIN conversation_members m
      ON m.conversation_id=f.conversation_id AND m.user_id=$2 WHERE f.id=$1`, [req.params.fileId, req.userId])).rows[0];
    return f ? { data: f.data } : fail(reply, 404, 'الملف غير موجود');
  });

  const delivered = id => pool.query('UPDATE conversation_members SET delivered_at=now() WHERE user_id=$1', [id]);

  app.post('/api/v2/chats', async (req, reply) => {
    const other = (await pool.query('SELECT user_id FROM credentials WHERE username=$1',
      [String(req.body?.username ?? '').trim().toLowerCase()])).rows[0]?.user_id;
    if (!other || other === req.userId) return fail(reply, 404, 'المستخدم غير موجود');
    const db = await pool.connect();
    try {
      await db.query('BEGIN');
      await db.query('SELECT pg_advisory_xact_lock(hashtext($1))', [[req.userId, other].sort().join(':')]);
      let id = (await db.query(`SELECT c.id FROM conversations c
        JOIN conversation_members a ON a.conversation_id=c.id AND a.user_id=$1
        JOIN conversation_members b ON b.conversation_id=c.id AND b.user_id=$2
        WHERE c.kind='direct' LIMIT 1`, [req.userId, other])).rows[0]?.id;
      if (!id) {
        id = randomUUID();
        await db.query("INSERT INTO conversations (id,kind,created_by) VALUES ($1,'direct',$2)", [id, req.userId]);
        await db.query('INSERT INTO conversation_members (conversation_id,user_id) VALUES ($1,$2),($1,$3)', [id, req.userId, other]);
      }
      await db.query('COMMIT');
      return { id };
    } catch (e) { await db.query('ROLLBACK'); throw e; } finally { db.release(); }
  });

  app.post('/api/v2/groups', async (req, reply) => {
    const title = String(req.body?.title ?? '').trim();
    const names = Array.isArray(req.body?.usernames) ? [...new Set(req.body.usernames.map(n => String(n).trim().toLowerCase()))] : [];
    if (!title || title.length > 60 || !names.length || names.length > 99) return fail(reply, 400, 'أدخل اسم المجموعة وأعضاءها');
    const found = (await pool.query('SELECT user_id, username FROM credentials WHERE username = ANY($1::text[])', [names])).rows;
    if (found.length !== names.length) return fail(reply, 404, 'غير مسجل: ' + names.filter(n => !found.some(f => f.username === n)).join('، '));
    const id = randomUUID();
    const ids = [...new Set([req.userId, ...found.map(f => f.user_id)])];
    await pool.query(`WITH c AS (INSERT INTO conversations (id,kind,title,created_by) VALUES ($1,'group',$2,$3) RETURNING id)
      INSERT INTO conversation_members (conversation_id,user_id) SELECT c.id, unnest($4::uuid[]) FROM c`, [id, title, req.userId, ids]);
    return { id };
  });

  app.post('/api/v2/messages/:mid/delete', async (req, reply) => {
    const old = (await pool.query('SELECT body FROM messages WHERE id=$1 AND sender_id=$2', [req.params.mid, req.userId])).rows[0];
    if (!old) return fail(reply, 404, 'الرسالة غير موجودة');
    await pool.query('UPDATE messages SET body=$2 WHERE id=$1', [req.params.mid, '🚫 تم حذف هذه الرسالة']);
    if (old.body.startsWith('📎|')) await pool.query('DELETE FROM files WHERE id::text=$1', [old.body.split('|')[1]]);
    return { ok: true };
  });

  const avatarTable = () => pool.query(`CREATE TABLE IF NOT EXISTS avatars (
    user_id UUID PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE, data TEXT NOT NULL)`);

  app.get('/api/v2/users', async req => {
    await avatarTable();
    const r = await pool.query(`SELECT c.username, coalesce(nullif(u.display_name,''), c.username) AS name, u.about,
        a.data AS avatar, c.user_id=$1 AS me
      FROM credentials c JOIN app_users u ON u.id=c.user_id LEFT JOIN avatars a ON a.user_id=c.user_id
      ORDER BY name LIMIT 200`, [req.userId]);
    return { items: r.rows };
  });

  app.post('/api/v2/me', { bodyLimit: 256 * 1024 }, async (req, reply) => {
    const { name, about, avatar } = req.body ?? {};
    const bad = (v, max) => v !== undefined && (typeof v !== 'string' || v.length > max);
    if (bad(name, 60) || bad(about, 280) || bad(avatar, 200000)) return fail(reply, 400, 'بيانات غير صالحة');
    await pool.query('UPDATE app_users SET display_name=coalesce($2,display_name), about=coalesce($3,about), updated_at=now() WHERE id=$1',
      [req.userId, name?.trim() ?? null, about ?? null]);
    if (avatar) {
      await avatarTable();
      await pool.query('INSERT INTO avatars (user_id,data) VALUES ($1,$2) ON CONFLICT (user_id) DO UPDATE SET data=EXCLUDED.data', [req.userId, avatar]);
    }
    return { ok: true };
  });

  const typing = new Map();
  app.post('/api/v2/chats/:id/typing', async req => {
    const u = (await pool.query(`SELECT c.username FROM conversation_members m JOIN credentials c ON c.user_id=m.user_id
      WHERE m.conversation_id=$1 AND m.user_id=$2`, [req.params.id, req.userId])).rows[0];
    if (u) typing.set(`${req.params.id}/${u.username}`, { chat: req.params.id, user: req.userId, name: u.username, at: Date.now() });
    return { ok: true };
  });

  app.post('/api/v2/messages/:mid/forward', async (req, reply) => {
    const target = String(req.body?.chatId ?? '');
    const old = (await pool.query(`SELECT m.body FROM messages m JOIN conversation_members s
      ON s.conversation_id=m.conversation_id AND s.user_id=$2 WHERE m.id=$1`, [req.params.mid, req.userId])).rows[0];
    if (!old || !await member(target, req.userId)) return fail(reply, 404, 'تعذر التحويل');
    let body = old.body.replace(/^↩[^\u2063]*\u2063\s*/, '');
    if (body.startsWith('📎|')) {
      const parts = body.split('|');
      const fileId = randomUUID();
      await pool.query('INSERT INTO files (id,conversation_id,data) SELECT $1,$2,data FROM files WHERE id::text=$3', [fileId, target, parts[1]]);
      parts[1] = fileId;
      body = parts.join('|');
    }
    await pool.query('INSERT INTO messages (id,conversation_id,sender_id,client_message_id,body) VALUES ($1,$2,$3,$4,$5)',
      [randomUUID(), target, req.userId, randomUUID(), body]);
    return { ok: true };
  });

  app.post('/api/v2/messages/:mid/edit', async (req, reply) => {
    const text = String(req.body?.body ?? '').trim();
    const old = (await pool.query('SELECT body FROM messages WHERE id=$1 AND sender_id=$2', [req.params.mid, req.userId])).rows[0];
    if (!old || !text || text.length > 9800 || old.body.includes('📎|') || old.body.startsWith('🚫')) return fail(reply, 400, 'تعذر التعديل');
    const prefix = old.body.match(/^↩[^\u2063]*\u2063\s*/)?.[0] ?? '';
    await pool.query('UPDATE messages SET body=$2 WHERE id=$1', [req.params.mid, prefix + text + '\u2064']);
    return { ok: true };
  });

  const statusTable = () => pool.query(`CREATE TABLE IF NOT EXISTS statuses (id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_users(id) ON DELETE CASCADE, text TEXT NOT NULL, image TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now())`);
  const visible = `s.created_at > now() - interval '24 hours' AND (s.user_id=$1 OR EXISTS (SELECT 1 FROM conversation_members a
    JOIN conversation_members b ON b.conversation_id=a.conversation_id WHERE a.user_id=$1 AND b.user_id=s.user_id))`;

  app.post('/api/v2/status', { bodyLimit: 3 * 1024 * 1024 }, async (req, reply) => {
    const text = String(req.body?.text ?? '').trim(), image = req.body?.image ?? null;
    if ((!text && !image) || text.length > 500 || (image !== null && typeof image !== 'string')) return fail(reply, 400, 'حالة غير صالحة');
    await statusTable();
    await pool.query('INSERT INTO statuses (id,user_id,text,image) VALUES ($1,$2,$3,$4)', [randomUUID(), req.userId, text, image]);
    return { ok: true };
  });

  app.get('/api/v2/status', async req => {
    await statusTable();
    const r = await pool.query(`SELECT s.id, c.username, s.created_at, s.user_id=$1 AS mine FROM statuses s
      JOIN credentials c ON c.user_id=s.user_id WHERE ${visible} ORDER BY s.created_at DESC LIMIT 100`, [req.userId]);
    return { items: r.rows };
  });

  app.get('/api/v2/status/:sid', async (req, reply) => {
    const r = await pool.query(`SELECT s.text, s.image FROM statuses s WHERE ${visible} AND s.id=$2`, [req.userId, req.params.sid]);
    return r.rows[0] ?? fail(reply, 404, 'انتهت الحالة');
  });

  app.post('/api/v2/status/:sid/delete', async req => {
    await pool.query('DELETE FROM statuses WHERE id=$1 AND user_id=$2', [req.params.sid, req.userId]);
    return { ok: true };
  });

  app.get('/api/v2/chats', async req => {
    await delivered(req.userId);
    const r = await pool.query(`SELECT c.id,
        coalesce(c.title, (SELECT o.username FROM conversation_members om JOIN credentials o ON o.user_id=om.user_id
          WHERE om.conversation_id=c.id AND om.user_id<>$1 LIMIT 1), '') AS title,
        coalesce(l.body,'') AS preview, l.created_at AS time,
        (SELECT count(*)::int FROM messages x WHERE x.conversation_id=c.id AND x.sender_id<>$1
          AND (me.read_at IS NULL OR x.created_at>me.read_at)) AS unread
      FROM conversation_members me JOIN conversations c ON c.id=me.conversation_id
      LEFT JOIN LATERAL (SELECT body, created_at FROM messages WHERE conversation_id=c.id ORDER BY created_at DESC LIMIT 1) l ON true
      WHERE me.user_id=$1 ORDER BY coalesce(l.created_at, c.created_at) DESC`, [req.userId]);
    return { items: r.rows };
  });

  app.get('/api/v2/chats/:id/messages', async (req, reply) => {
    const mine = await pool.query('UPDATE conversation_members SET read_at=now() WHERE conversation_id=$1 AND user_id=$2',
      [req.params.id, req.userId]);
    if (!mine.rowCount) return fail(reply, 404, 'المحادثة غير موجودة');
    await delivered(req.userId);
    const r = await pool.query(`SELECT * FROM (SELECT m.id, m.body, m.sender_id=$2 AS mine, m.created_at, s.username AS sender,
        CASE WHEN NOT EXISTS (SELECT 1 FROM conversation_members o WHERE o.conversation_id=m.conversation_id AND o.user_id<>$2
               AND (o.read_at IS NULL OR o.read_at<m.created_at)) THEN 2
             WHEN NOT EXISTS (SELECT 1 FROM conversation_members o WHERE o.conversation_id=m.conversation_id AND o.user_id<>$2
               AND (o.delivered_at IS NULL OR o.delivered_at<m.created_at)) THEN 1 ELSE 0 END AS status
      FROM messages m LEFT JOIN credentials s ON s.user_id=m.sender_id
      WHERE m.conversation_id=$1 ORDER BY m.created_at DESC LIMIT 200) t ORDER BY created_at`, [req.params.id, req.userId]);
    const info = (await pool.query(`SELECT c.kind='group' AS "group", string_agg(u.username, '، ') AS members,
        max(m.delivered_at) AS "lastSeen", coalesce(max(m.delivered_at) > now() - interval '10 seconds', false) AS online
      FROM conversations c JOIN conversation_members m ON m.conversation_id=c.id AND m.user_id<>$2
      JOIN credentials u ON u.user_id=m.user_id WHERE c.id=$1 GROUP BY c.kind`, [req.params.id, req.userId])).rows[0];
    const who = [...typing.values()].filter(t => t.chat === req.params.id && t.user !== req.userId && Date.now() - t.at < 4000);
    return { items: r.rows, ...info, typing: who.map(t => t.name).join('، ') };
  });
}
