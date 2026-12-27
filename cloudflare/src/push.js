let cached = { token: '', until: 0 };
const enc = new TextEncoder();
const b64 = data => btoa(String.fromCharCode(...new Uint8Array(data))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const part = obj => b64(enc.encode(JSON.stringify(obj)));

async function accessToken(account) {
  if (cached.until > Date.now()) return cached.token;
  const der = Uint8Array.from(atob(account.private_key.replace(/-----[^-]+-----|\s/g, '')), c => c.charCodeAt(0));
  const key = await crypto.subtle.importKey('pkcs8', der, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['sign']);
  const now = Math.floor(Date.now() / 1000);
  const head = part({ alg: 'RS256', typ: 'JWT' }) + '.' + part({ iss: account.client_email, iat: now, exp: now + 3600,
    scope: 'https://www.googleapis.com/auth/firebase.messaging', aud: 'https://oauth2.googleapis.com/token' });
  const jwt = head + '.' + b64(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', key, enc.encode(head)));
  const r = await fetch('https://oauth2.googleapis.com/token', { method: 'POST',
    body: new URLSearchParams({ grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer', assertion: jwt }) });
  if (!r.ok) throw new Error('oauth ' + r.status);
  cached = { token: (await r.json()).access_token, until: Date.now() + 3000e3 };
  return cached.token;
}

export async function push(env, chat, sender, text) {
  const { results } = await env.DB.prepare(`SELECT t.token, coalesce(c.title, u.username) AS title FROM members m
    JOIN tokens t ON t.user=m.user JOIN chats c ON c.id=m.chat JOIN users u ON u.id=?2
    WHERE m.chat=?1 AND m.user<>?2 LIMIT 40`).bind(chat, sender).all();
  if (!results.length) return;
  const account = JSON.parse(env.FCM_KEY);
  const auth = await accessToken(account);
  const call = text.startsWith('📞|');
  await Promise.all(results.map(async t => {
    const r = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: 'POST', headers: { Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: { token: t.token, data: { chat, title: t.title, body: text.slice(0, 200) },
        android: { priority: 'HIGH', ttl: call ? '30s' : '86400s' } } }) });
    if (r.status === 404) await env.DB.prepare('DELETE FROM tokens WHERE token=?').bind(t.token).run();
    else if (!r.ok) console.error('fcm', r.status, await r.text());
  }));
}
