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

  app.get('/api/v2/chats', async req => {
    await delivered(req.userId);
    const r = await pool.query(`SELECT c.id, o.username AS title, coalesce(l.body,'') AS preview, l.created_at AS time,
        (SELECT count(*)::int FROM messages x WHERE x.conversation_id=c.id AND x.sender_id<>$1
          AND (me.read_at IS NULL OR x.created_at>me.read_at)) AS unread
      FROM conversation_members me JOIN conversations c ON c.id=me.conversation_id AND c.kind='direct'
      JOIN conversation_members om ON om.conversation_id=c.id AND om.user_id<>$1
      JOIN credentials o ON o.user_id=om.user_id
      LEFT JOIN LATERAL (SELECT body, created_at FROM messages WHERE conversation_id=c.id ORDER BY created_at DESC LIMIT 1) l ON true
      WHERE me.user_id=$1 ORDER BY l.created_at DESC NULLS LAST`, [req.userId]);
    return { items: r.rows };
  });

  app.get('/api/v2/chats/:id/messages', async (req, reply) => {
    const mine = await pool.query('UPDATE conversation_members SET read_at=now() WHERE conversation_id=$1 AND user_id=$2',
      [req.params.id, req.userId]);
    if (!mine.rowCount) return fail(reply, 404, 'المحادثة غير موجودة');
    await delivered(req.userId);
    const r = await pool.query(`SELECT * FROM (SELECT m.id, m.body, m.sender_id=$2 AS mine, m.created_at,
        CASE WHEN m.created_at<=o.read_at THEN 2 WHEN m.created_at<=o.delivered_at THEN 1 ELSE 0 END AS status
      FROM messages m JOIN conversation_members o ON o.conversation_id=m.conversation_id AND o.user_id<>$2
      WHERE m.conversation_id=$1 ORDER BY m.created_at DESC LIMIT 100) t ORDER BY created_at`, [req.params.id, req.userId]);
    return { items: r.rows };
  });
}
