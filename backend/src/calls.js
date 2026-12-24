import { randomUUID } from 'node:crypto';

const rooms = new Map();
const page = `<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>LM Line</title><style>body{margin:0;background:#0d1b2a;color:#fff;font-family:sans-serif;text-align:center}
video{width:100%;height:70vh;object-fit:cover;background:#000}#me{position:fixed;top:12px;left:12px;width:30%;height:24vh;border-radius:10px}
button{margin:8px;padding:16px 22px;border:0;border-radius:30px;background:#1565c0;color:#fff;font-size:18px}#end{background:#c62828}</style>
<video id="them" autoplay playsinline></video><video id="me" autoplay playsinline muted></video><p id="s">اضغط انضمام</p>
<button id="go">انضمام</button><button id="mic">كتم الصوت</button><button id="cam">الكاميرا</button><button id="end">إنهاء</button>
<script>
const $=i=>document.getElementById(i), video=new URLSearchParams(location.search).get('video')==='1';
const me=Math.random().toString(36).slice(2), base=location.pathname;
let pc, stream, timer, waiting=[];
if(!video){$('me').hidden=true;$('cam').hidden=true}
const send=m=>fetch(base+'/signal',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({from:me,msg:m})});
async function handle(m){
  if(m.join){await pc.setLocalDescription(await pc.createOffer());await send({sdp:pc.localDescription})}
  else if(m.sdp){await pc.setRemoteDescription(m.sdp);for(const c of waiting.splice(0))await pc.addIceCandidate(c);
    if(m.sdp.type==='offer'){await pc.setLocalDescription(await pc.createAnswer());await send({sdp:pc.localDescription})}}
  else if(m.ice){pc.remoteDescription?await pc.addIceCandidate(m.ice):waiting.push(m.ice)}
  else if(m.bye)stop('انتهت المكالمة')
}
async function poll(){
  try{const r=await(await fetch(base+'/poll?from='+me)).json();for(const m of r.items)await handle(m)}catch(e){}
  if(pc)timer=setTimeout(poll,1000)
}
function stop(text){clearTimeout(timer);if(pc){pc.close();pc=null}stream&&stream.getTracks().forEach(t=>t.stop());$('s').textContent=text;$('go').hidden=false}
$('go').onclick=async()=>{
  $('go').hidden=true;
  try{stream=await navigator.mediaDevices.getUserMedia({audio:true,video})}catch(e){return stop('اسمح بالميكروفون والكاميرا')}
  $('me').srcObject=stream;
  pc=new RTCPeerConnection({iceServers:[{urls:'stun:stun.l.google.com:19302'}]});
  stream.getTracks().forEach(t=>pc.addTrack(t,stream));
  pc.ontrack=e=>$('them').srcObject=e.streams[0];
  pc.onicecandidate=e=>e.candidate&&send({ice:e.candidate});
  pc.onconnectionstatechange=()=>$('s').textContent={connected:'متصل',failed:'تعذر الاتصال بين الشبكتين'}[pc.connectionState]||'جارٍ الاتصال…';
  $('s').textContent='بانتظار الطرف الآخر…';
  const r=await send({join:true});if(!r.ok)return stop('المكالمة منتهية أو ممتلئة');
  poll()
};
$('mic').onclick=()=>stream&&stream.getAudioTracks().forEach(t=>{t.enabled=!t.enabled;$('mic').textContent=t.enabled?'كتم الصوت':'تشغيل الصوت'});
$('cam').onclick=()=>stream&&stream.getVideoTracks().forEach(t=>t.enabled=!t.enabled);
$('end').onclick=()=>{if(pc)send({bye:true});stop('انتهت المكالمة')};
addEventListener('pagehide',()=>pc&&navigator.sendBeacon(base+'/signal',new Blob([JSON.stringify({from:me,msg:{bye:true}})],{type:'application/json'})));
</script></html>`;

export function callRoutes(app, pool) {
  app.post('/api/v2/chats/:id/call', async (req, reply) => {
    const ok = await pool.query('SELECT 1 FROM conversation_members WHERE conversation_id=$1 AND user_id=$2', [req.params.id, req.userId]);
    if (!ok.rowCount) return reply.code(404).send({ error: { message: 'المحادثة غير موجودة' } });
    const room = randomUUID();
    rooms.set(room, new Map());
    setTimeout(() => rooms.delete(room), 6 * 3600 * 1000).unref();
    await pool.query('INSERT INTO messages (id,conversation_id,sender_id,client_message_id,body) VALUES ($1,$2,$3,$4,$5)',
      [randomUUID(), req.params.id, req.userId, randomUUID(), `📞|${room}|${req.body?.video ? 1 : 0}`]);
    return { room };
  });

  app.get('/call/:room', async (req, reply) => reply.type('text/html; charset=utf-8').send(page));

  app.post('/call/:room/signal', async (req, reply) => {
    const peers = rooms.get(req.params.room);
    const { from, msg } = req.body ?? {};
    if (!peers || typeof from !== 'string' || !msg || (!peers.has(from) && peers.size >= 2)) return reply.code(409).send({});
    if (!peers.has(from)) peers.set(from, []);
    for (const [id, queue] of peers) if (id !== from && queue.length < 200) queue.push(msg);
    if (msg.bye) peers.delete(from);
    return { ok: true };
  });

  app.get('/call/:room/poll', async req => ({ items: rooms.get(req.params.room)?.get(req.query.from)?.splice(0) ?? [] }));
}
