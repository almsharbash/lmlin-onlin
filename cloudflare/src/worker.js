import { page } from './page.js';
import { push } from './push.js';

const SCHEMA = [
  'users(id TEXT PRIMARY KEY, username TEXT UNIQUE, salt TEXT, hash TEXT, name TEXT, about TEXT DEFAULT \'\', avatar TEXT, seen INTEGER DEFAULT 0)',
  'chats(id TEXT PRIMARY KEY, kind TEXT, title TEXT, owner TEXT, at INTEGER)',
  'members(chat TEXT, user TEXT, read_at INTEGER DEFAULT 0, PRIMARY KEY(chat,user))',
  'messages(id TEXT PRIMARY KEY, chat TEXT, sender TEXT, client TEXT, body TEXT, at INTEGER, UNIQUE(sender,client))',
  'files(id TEXT PRIMARY KEY, chat TEXT, data TEXT)',
  'reactions(mid TEXT, user TEXT, emoji TEXT, PRIMARY KEY(mid,user))',
  'blocks(blocker TEXT, blocked TEXT, PRIMARY KEY(blocker,blocked))',
  'typing(chat TEXT, user TEXT, at INTEGER, PRIMARY KEY(chat,user))',
  'statuses(id TEXT PRIMARY KEY, user TEXT, text TEXT, image TEXT, at INTEGER)',
  'tokens(token TEXT PRIMARY KEY, user TEXT)',
  'pins(chat TEXT PRIMARY KEY, mid TEXT)',
  'timers(chat TEXT PRIMARY KEY, seconds INTEGER, since INTEGER)',
  'attempts(username TEXT PRIMARY KEY, n INTEGER, at INTEGER)',
  'peers(room TEXT, peer TEXT, PRIMARY KEY(room,peer))',
  'signals(id INTEGER PRIMARY KEY AUTOINCREMENT, room TEXT, peer TEXT, msg TEXT)'
].map(t => 'CREATE TABLE IF NOT EXISTS ' + t).concat(
  'CREATE INDEX IF NOT EXISTS m_chat ON messages(chat,at)', 'CREATE INDEX IF NOT EXISTS mem_user ON members(user)',
  "DELETE FROM messages WHERE body='🚫 تم حذف هذه الرسالة'");

let ready;
const enc = new TextEncoder();
const hex = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, '0')).join('');
const uuid = () => crypto.randomUUID();
const iso = ms => ms ? new Date(ms).toISOString() : null;
const json = (data, status = 200) => Response.json(data, { status });
class Fail extends Error { constructor(status, message) { super(message); this.status = status; } }
const need = (ok, message = 'غير موجود', status = 404) => { if (!ok) throw new Fail(status, message); return ok; };

async function hashPassword(password, salt) {
  const key = await crypto.subtle.importKey('raw', enc.encode(password), 'PBKDF2', false, ['deriveBits']);
  return hex(await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt: enc.encode(salt), iterations: 20000 }, key, 256));
}
async function sign(text, secret) {
  const key = await crypto.subtle.importKey('raw', enc.encode(secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return hex(await crypto.subtle.sign('HMAC', key, enc.encode(text)));
}
async function token(id, secret) {
  const head = `${id}.${Date.now() + 90 * 864e5}`;
  return `${head}.${await sign(head, secret)}`;
}

async function handle(req, env, ctx) {
  const url = new URL(req.url), path = url.pathname;
  if (path === '/health') return json({ status: 'ok' });
  need(env.JWT_SECRET?.length >= 32, 'أضف JWT_SECRET (32 حرفاً على الأقل) في إعدادات Cloudflare', 500);
  ready ??= env.DB.batch(SCHEMA.map(s => env.DB.prepare(s))).catch(e => { ready = null; throw e; });
  await ready;
  const q = (sql, ...args) => env.DB.prepare(sql).bind(...args);
  const all = async (sql, ...args) => (await q(sql, ...args).all()).results;
  const one = (sql, ...args) => q(sql, ...args).first();
  const run = async (sql, ...args) => (await q(sql, ...args).run()).meta.changes;
  if (+req.headers.get('content-length') > 3e6) throw new Fail(413, 'الحجم كبير، الحد نحو 1.4 ميغابايت');
  const body = req.method === 'POST' ? await req.json().catch(() => ({})) : {};
  const str = v => String(v ?? '');
  const name = v => str(v).normalize('NFKC').trim().toLowerCase().replace(/[٠-٩۰-۹]/g, d => d.charCodeAt(0) & 15);
  const userId = async v => (await one('SELECT id FROM users WHERE username=?', name(v)))?.id;
  let m;

  if ((m = path.match(/^\/call\/([\w-]+)(\/signal|\/poll)?$/))) {
    const [, room, action] = m;
    if (!action) return new Response(page, { headers: { 'Content-Type': 'text/html; charset=utf-8' } });
    if (action === '/poll') {
      const rows = await all('SELECT id,msg FROM signals WHERE room=? AND peer=? ORDER BY id', room, str(url.searchParams.get('from')));
      if (rows.length) await run('DELETE FROM signals WHERE room=? AND peer=? AND id<=?', room, url.searchParams.get('from'), rows.at(-1).id);
      return json({ items: rows.map(r => JSON.parse(r.msg)) });
    }
    need(await one("SELECT 1 FROM messages WHERE body LIKE ?", `📞|${room}|%`));
    const peers = (await all('SELECT peer FROM peers WHERE room=?', room)).map(p => p.peer);
    const from = str(body.from);
    need(from && body.msg && (peers.includes(from) || peers.length < 2), 'المكالمة ممتلئة', 409);
    await run('INSERT OR IGNORE INTO peers VALUES (?,?)', room, from);
    for (const p of peers) if (p !== from) await run('INSERT INTO signals (room,peer,msg) VALUES (?,?,?)', room, p, JSON.stringify(body.msg));
    if (body.msg.bye) await run('DELETE FROM peers WHERE room=? AND peer=?', room, from);
    return json({ ok: true });
  }

  if (path === '/auth/register' || path === '/auth/login') {
    const username = name(body.username), password = str(body.password);
    need(/^[\p{L}\p{M}\p{N}_.+-]{3,30}$/u.test(username) && password.length >= 8 && password.length <= 200,
      'اسم المستخدم 3-30 حرفاً أو رقماً بلا مسافات، وكلمة المرور 8 أحرف على الأقل', 400);
    let user = await one('SELECT id,salt,hash FROM users WHERE username=?', username);
    if (path === '/auth/login') {
      const tries = await one('SELECT n FROM attempts WHERE username=? AND at>?', username, Date.now() - 9e5);
      need(!(tries?.n >= 10), 'محاولات كثيرة، انتظر 15 دقيقة', 429);
      if (!user || await hashPassword(password, user.salt) !== user.hash) {
        await run('INSERT INTO attempts VALUES (?1,1,?2) ON CONFLICT(username) DO UPDATE SET n=CASE WHEN at>?2-900000 THEN n+1 ELSE 1 END, at=?2', username, Date.now());
        need(false, 'بيانات الدخول غير صحيحة', 401);
      }
      await run('DELETE FROM attempts WHERE username=?', username);
    }
    if (path === '/auth/register') {
      need(!env.INVITE_CODE || str(body.invite).trim() === env.INVITE_CODE, 'رمز الدعوة غير صحيح', 403);
      need(!user, 'اسم المستخدم محجوز', 409);
      const salt = uuid();
      user = { id: uuid() };
      await run('INSERT INTO users (id,username,salt,hash,name) VALUES (?,?,?,?,?)', user.id, username, salt, await hashPassword(password, salt), str(body.name).trim().slice(0, 60) || username);
    }
    return json({ id: user.id, token: await token(user.id, env.JWT_SECRET) });
  }

  const [uid, exp, sig] = str(req.headers.get('authorization')).replace('Bearer ', '').split('.');
  need(uid && +exp > Date.now() && sig === await sign(`${uid}.${exp}`, env.JWT_SECRET), 'سجّل الدخول من جديد', 401);
  const now = Date.now();
  await run('UPDATE users SET seen=?1 WHERE id=?2 AND seen<?1-8000', now, uid);

  const member = async chat => need(await one('SELECT read_at FROM members WHERE chat=? AND user=?', chat, uid), 'المحادثة غير موجودة');
  const group = chat => one("SELECT c.owner=?2 AS admin FROM chats c JOIN members m ON m.chat=c.id AND m.user=?2 WHERE c.id=?1 AND c.kind='group'", chat, uid);
  const post = async (chat, text, client = uuid()) => {
    await member(chat);
    need(!await one(`SELECT 1 FROM chats c JOIN members o ON o.chat=c.id AND o.user<>?2 JOIN blocks b
      ON (b.blocker=?2 AND b.blocked=o.user) OR (b.blocker=o.user AND b.blocked=?2) WHERE c.id=?1 AND c.kind='direct'`, chat, uid),
      'لا يمكن الإرسال: المحادثة محظورة', 403);
    const added = await run('INSERT OR IGNORE INTO messages VALUES (?,?,?,?,?,?)', uuid(), chat, uid, client, text, now);
    if (added && env.FCM_KEY) {
      const job = push(env, chat, uid, text).catch(e => console.error('push', e.message));
      if (ctx) ctx.waitUntil(job); else await job;
    }
  };
  const newChat = async (kind, title, users) => {
    const id = uuid();
    await env.DB.batch([q('INSERT INTO chats VALUES (?,?,?,?,?)', id, kind, title, uid, now),
      ...users.map(u => q('INSERT INTO members (chat,user) VALUES (?,?)', id, u))]);
    return id;
  };
  const addFile = async (chat, data) => {
    need(data.length <= 1.9e6, 'الملف كبير، الحد نحو 1.4 ميغابايت', 413);
    const id = uuid();
    await run('INSERT INTO files VALUES (?,?,?)', id, chat, data);
    return id;
  };

  if (path === '/api/v2/chats' && req.method === 'POST') {
    const other = await userId(body.username);
    need(other && other !== uid, 'المستخدم غير موجود');
    const old = await one(`SELECT c.id FROM chats c JOIN members a ON a.chat=c.id AND a.user=? JOIN members b ON b.chat=c.id AND b.user=?
      WHERE c.kind='direct'`, uid, other);
    return json({ id: old?.id ?? await newChat('direct', null, [uid, other]) });
  }
  if (path === '/api/v2/chats') {
    return json({ items: (await all(`SELECT c.id, c.kind,
      coalesce(c.title,(SELECT u.username FROM members o JOIN users u ON u.id=o.user WHERE o.chat=c.id AND o.user<>?1 LIMIT 1),'') AS title,
      coalesce((SELECT body FROM messages WHERE chat=c.id ORDER BY at DESC LIMIT 1),'') AS preview,
      (SELECT max(at) FROM messages WHERE chat=c.id) AS last, c.at,
      (SELECT count(*) FROM messages x WHERE x.chat=c.id AND x.at>me.read_at AND x.sender<>?1) AS unread
      FROM members me JOIN chats c ON c.id=me.chat WHERE me.user=?1 ORDER BY coalesce(last,c.at) DESC`, uid))
      .map(c => ({ ...c, time: iso(c.last) })) });
  }
  if (path === '/api/v2/groups') {
    const title = str(body.title).trim(), names = [...new Set((body.usernames ?? []).map(name))];
    need(title && title.length <= 60 && names.length && names.length < 50, 'أدخل اسم المجموعة وأعضاءها', 400);
    const ids = [];
    for (const n of names) ids.push(need(await userId(n), 'غير مسجل: ' + n));
    return json({ id: await newChat('group', title, [...new Set([uid, ...ids])]) });
  }

  if ((m = path.match(/^\/api\/(?:v1\/conversations|v2\/chats)\/([\w-]+)\/(\w+)$/))) {
    const [, chat, action] = m;
    const mine = await member(chat);
    if (action === 'messages' && req.method === 'POST') {
      const text = str(body.body).trim();
      need(text && text.length <= 10000 && body.clientMessageId && !text.startsWith('📎|') && !text.startsWith('📞|'), 'رسالة غير صالحة', 400);
      await post(chat, text, str(body.clientMessageId));
      return json({ ok: true });
    }
    if (action === 'timer' && req.method === 'POST') {
      const seconds = [0, 86400, 604800].includes(body.seconds) ? body.seconds : 0;
      if (seconds) await run('INSERT OR REPLACE INTO timers VALUES (?,?,?)', chat, seconds, now);
      else await run('DELETE FROM timers WHERE chat=?', chat);
      return json({ ok: true });
    }
    if (action === 'messages') {
      const timer = await one('SELECT seconds,since FROM timers WHERE chat=?', chat);
      if (timer) {
        const old = now - timer.seconds * 1000;
        await run(`DELETE FROM files WHERE id IN (SELECT substr(body,3,36) FROM messages WHERE chat=? AND at>=? AND at<? AND body LIKE '📎|%')`, chat, timer.since, old);
        await run('DELETE FROM messages WHERE chat=? AND at>=? AND at<?', chat, timer.since, old);
      }
      const rows = await all(`SELECT * FROM (SELECT x.id,x.body,x.at,x.sender=?2 AS mine,u.username AS sender,
        (SELECT group_concat(emoji,'') FROM reactions r WHERE r.mid=x.id) AS reactions
        FROM messages x LEFT JOIN users u ON u.id=x.sender WHERE x.chat=?1 ORDER BY x.at DESC LIMIT 200) ORDER BY at`, chat, uid);
      const last = rows.findLast(r => !r.mine);
      if (last && last.at > mine.read_at) await run('UPDATE members SET read_at=? WHERE chat=? AND user=?', now, chat, uid);
      const others = await all('SELECT u.username,u.seen,o.read_at FROM members o JOIN users u ON u.id=o.user WHERE o.chat=? AND o.user<>?', chat, uid);
      const read = Math.min(...others.map(o => o.read_at)), seen = Math.min(...others.map(o => o.seen));
      const isGroup = !!await group(chat);
      return json({
        items: rows.map(r => ({ ...r, mine: !!r.mine, created_at: iso(r.at), status: r.at <= read ? 2 : r.at <= seen ? 1 : 0 })),
        pinned: await one('SELECT x.id,x.body FROM pins p JOIN messages x ON x.id=p.mid AND x.chat=p.chat WHERE p.chat=?', chat),
        timer: timer?.seconds ?? 0, group: isGroup, members: others.map(o => o.username).join('، '),
        online: !isGroup && others[0]?.seen > now - 15000, lastSeen: iso(others[0]?.seen),
        blocked: !!await one('SELECT 1 FROM blocks b JOIN members o ON o.user=b.blocked WHERE o.chat=? AND b.blocker=?', chat, uid),
        typing: (await all('SELECT u.username FROM typing t JOIN users u ON u.id=t.user WHERE t.chat=? AND t.user<>? AND t.at>?', chat, uid, now - 4000))
          .map(t => t.username).join('، ')
      });
    }
    if (action === 'files') {
      const fileName = str(body.name).replaceAll('|', '_').slice(-80), mime = str(body.mime).replaceAll('|', '').slice(0, 100);
      need(fileName && mime && body.data && body.clientMessageId, 'ملف غير صالح', 400);
      await post(chat, `📎|${await addFile(chat, str(body.data))}|${mime}|${fileName}`, str(body.clientMessageId));
      return json({ ok: true });
    }
    if (action === 'call') {
      const room = uuid();
      await post(chat, `📞|${room}|${body.video ? 1 : 0}`);
      return json({ room });
    }
    if (action === 'typing') {
      await run('INSERT OR REPLACE INTO typing VALUES (?,?,?)', chat, uid, now);
      return json({ ok: true });
    }
    if (action === 'block') {
      need(!await group(chat), 'غير متاح');
      const other = (await one('SELECT user FROM members WHERE chat=? AND user<>?', chat, uid))?.user;
      await run(body.blocked ? 'INSERT OR IGNORE INTO blocks VALUES (?,?)' : 'DELETE FROM blocks WHERE blocker=? AND blocked=?', uid, need(other));
      return json({ blocked: !!body.blocked });
    }
    const g = need(await group(chat), 'المجموعة غير موجودة');
    if (action === 'info') {
      const items = await all(`SELECT u.username, u.id=c.owner AS admin FROM members o JOIN users u ON u.id=o.user
        JOIN chats c ON c.id=o.chat WHERE o.chat=? ORDER BY u.username`, chat);
      return json({ admin: !!g.admin, items: items.map(i => ({ ...i, admin: !!i.admin })) });
    }
    if (action === 'add') {
      need(g.admin, 'للمشرف فقط', 403);
      await run('INSERT OR IGNORE INTO members (chat,user) VALUES (?,?)', chat, need(await userId(body.username), 'المستخدم غير موجود'));
      return json({ ok: true });
    }
    if (action === 'remove') {
      const id = body.username ? need(await userId(body.username)) : uid;
      need(id === uid || g.admin, 'غير مسموح', 403);
      await run('DELETE FROM members WHERE chat=? AND user=?', chat, id);
      await run('UPDATE chats SET owner=(SELECT user FROM members WHERE chat=?1 LIMIT 1) WHERE id=?1 AND owner=?2', chat, id);
      return json({ ok: true });
    }
  }

  if ((m = path.match(/^\/api\/v2\/messages\/([\w-]+)\/(\w+)$/))) {
    const [, id, action] = m;
    const msg = need(await one('SELECT x.* FROM messages x JOIN members o ON o.chat=x.chat AND o.user=? WHERE x.id=?', uid, id), 'الرسالة غير موجودة');
    const quote = msg.body.match(/^↩[^\u2063]*\u2063\s*/)?.[0] ?? '';
    if (action === 'react') {
      const emoji = str(body.emoji).slice(0, 8);
      need(emoji);
      if (!await run('DELETE FROM reactions WHERE mid=? AND user=? AND emoji=?', id, uid, emoji))
        await run('INSERT OR REPLACE INTO reactions VALUES (?,?,?)', id, uid, emoji);
    } else if (action === 'pin') {
      if (!await run('DELETE FROM pins WHERE chat=? AND mid=?', msg.chat, id))
        await run('INSERT OR REPLACE INTO pins VALUES (?,?)', msg.chat, id);
    } else if (action === 'info') {
      need(msg.sender === uid, 'ليست رسالتك', 403);
      const others = await all('SELECT u.username,u.seen,o.read_at FROM members o JOIN users u ON u.id=o.user WHERE o.chat=? AND o.user<>?', msg.chat, uid);
      return json({ items: others.map(o => ({ username: o.username, status: o.read_at >= msg.at ? 2 : o.seen >= msg.at ? 1 : 0 })) });
    } else if (action === 'forward') {
      const target = str(body.chatId);
      await member(target);
      let text = msg.body.slice(quote.length);
      if (text.startsWith('📎|')) {
        const parts = text.split('|');
        const file = need(await one('SELECT data FROM files WHERE id=?', parts[1]));
        parts[1] = await addFile(target, file.data);
        text = parts.join('|');
      }
      await post(target, text);
    } else {
      need(msg.sender === uid, 'ليست رسالتك', 403);
      if (action === 'delete') {
        if (msg.body.startsWith('📎|')) await run('DELETE FROM files WHERE id=?', msg.body.split('|')[1]);
        await env.DB.batch(['messages WHERE id=?', 'reactions WHERE mid=?', 'pins WHERE mid=?'].map(t => q('DELETE FROM ' + t, id)));
      } else {
        const text = str(body.body).trim();
        need(action === 'edit' && text && text.length <= 9800 && !/📎\||📞\||^🚫/.test(msg.body), 'تعذر التعديل', 400);
        await run('UPDATE messages SET body=? WHERE id=?', quote + text + '\u2064', id);
      }
    }
    return json({ ok: true });
  }

  if ((m = path.match(/^\/api\/v2\/files\/([\w-]+)$/))) {
    return json(need(await one('SELECT f.data FROM files f JOIN members o ON o.chat=f.chat AND o.user=? WHERE f.id=?', uid, m[1]), 'الملف غير موجود'));
  }
  if (path === '/api/v2/calls') {
    const rows = await all(`SELECT x.id,x.chat,x.body,x.at,x.sender=?1 AS mine,
      coalesce(c.title,(SELECT u.username FROM members o JOIN users u ON u.id=o.user WHERE o.chat=c.id AND o.user<>?1 LIMIT 1),'') AS title
      FROM members me JOIN messages x ON x.chat=me.chat JOIN chats c ON c.id=x.chat
      WHERE me.user=?1 AND x.body LIKE '📞|%' ORDER BY x.at DESC LIMIT 50`, uid);
    return json({ items: rows.map(r => ({ ...r, mine: !!r.mine, video: r.body.endsWith('|1'), created_at: iso(r.at) })) });
  }
  if (path === '/api/v2/push') {
    const t = str(body.token);
    need(t && t.length < 4096, 'رمز غير صالح', 400);
    await run('INSERT OR REPLACE INTO tokens VALUES (?,?)', t, uid);
    return json({ enabled: !!env.FCM_KEY });
  }
  if (path === '/api/v2/invite') return json({ code: env.INVITE_CODE ?? '' });
  if (path === '/api/v2/users') {
    const rows = await all('SELECT username,name,about,avatar,id=? AS me FROM users ORDER BY name LIMIT 100', uid);
    return json({ items: rows.map(u => ({ ...u, me: !!u.me })) });
  }
  if (path === '/api/v2/me') {
    const { name: display, about, avatar } = body;
    need(!(display?.length > 60) && !(about?.length > 280) && !(avatar?.length > 200000), 'بيانات غير صالحة', 400);
    await run('UPDATE users SET name=coalesce(?,name), about=coalesce(?,about), avatar=coalesce(?,avatar) WHERE id=?',
      display?.trim() || null, about ?? null, avatar ?? null, uid);
    return json({ ok: true });
  }
  if (path === '/api/v2/password') {
    const u = await one('SELECT salt,hash FROM users WHERE id=?', uid);
    const next = str(body.next);
    need(next.length >= 8 && next.length <= 200 && u && await hashPassword(str(body.old), u.salt) === u.hash,
      'كلمة المرور الحالية خاطئة أو الجديدة قصيرة', 400);
    const salt = uuid();
    await run('UPDATE users SET salt=?,hash=? WHERE id=?', salt, await hashPassword(next, salt), uid);
    return json({ ok: true });
  }

  const visible = `s.at>?2 AND (s.user=?1 OR EXISTS (SELECT 1 FROM members a JOIN members b ON b.chat=a.chat
    WHERE a.user=?1 AND b.user=s.user))`;
  const since = now - 864e5;
  if (path === '/api/v2/status' && req.method === 'POST') {
    const text = str(body.text).trim(), image = body.image ?? null;
    need((text || image) && text.length <= 500, 'حالة غير صالحة', 400);
    need(!image || image.length <= 1.9e6, 'الصورة كبيرة', 413);
    await run('DELETE FROM statuses WHERE at<?', since);
    await run('INSERT INTO statuses VALUES (?,?,?,?,?)', uuid(), uid, text, image, now);
    return json({ ok: true });
  }
  if (path === '/api/v2/status') {
    const rows = await all(`SELECT s.id,u.username,s.at,s.user=?1 AS mine FROM statuses s JOIN users u ON u.id=s.user
      WHERE ${visible} ORDER BY s.at DESC LIMIT 100`, uid, since);
    return json({ items: rows.map(s => ({ ...s, mine: !!s.mine, created_at: iso(s.at) })) });
  }
  if ((m = path.match(/^\/api\/v2\/status\/([\w-]+)(\/delete)?$/))) {
    if (m[2]) { await run('DELETE FROM statuses WHERE id=? AND user=?', m[1], uid); return json({ ok: true }); }
    return json(need(await one(`SELECT s.text,s.image FROM statuses s WHERE ${visible} AND s.id=?3`, uid, since, m[1]), 'انتهت الحالة'));
  }
  throw new Fail(404, 'غير موجود');
}

export default {
  async fetch(req, env, ctx) {
    try { return await handle(req, env, ctx); }
    catch (e) {
      if (!(e instanceof Fail)) console.error(e);
      return json({ error: { message: e instanceof Fail ? e.message : 'خطأ في الخادم' } }, e.status ?? 500);
    }
  }
};
