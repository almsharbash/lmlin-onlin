export const page = `<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,minimum-scale=1,maximum-scale=1,user-scalable=no"><title>LM Line</title>
<style>
*{box-sizing:border-box;margin:0;padding:0;-webkit-tap-highlight-color:transparent}
html,body{width:100%;height:100%;overflow:hidden}
body{position:fixed;inset:0;touch-action:none;user-select:none;display:flex;flex-direction:column;background:#0b141a;color:#fff;font-family:sans-serif;text-align:center;-webkit-text-size-adjust:none}
header{padding:4vmin 3vmin;z-index:2}h1{font-size:5.5vmin}#s{margin-top:2vmin;color:#aab4bd;font-size:4vmin}
main{flex:1;position:relative;display:flex;align-items:center;justify-content:center;min-height:0;overflow:hidden}
#them{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
#me{position:absolute;top:2vmin;left:3vmin;width:28%;max-height:45%;object-fit:cover;border-radius:4vmin;z-index:2;transform:scaleX(-1)}
#face{width:42vmin;height:42vmin;max-height:80%;aspect-ratio:1;border-radius:50%;background:#1565c0;display:flex;align-items:center;justify-content:center;font-size:11vmin}
.off{display:none!important}
nav{flex:none;margin:2.5vmin;padding:4vmin 1vmin;background:#151d22;border-radius:8vmin;display:grid;grid-template-columns:repeat(4,minmax(0,1fr));z-index:2}
button{background:none;border:0;color:#fff;font-size:3.4vmin;min-width:0;font-family:inherit}
button i{display:flex;width:16vmin;height:16vmin;margin:0 auto 2vmin;border-radius:50%;background:#232d33;align-items:center;justify-content:center;transition:transform .1s}
button:active i{transform:scale(.9);background:#3a474f}button.on i{background:#fff}button.on svg{stroke:#0b141a}
#end i{background:#e9003f}
svg{width:7vmin;height:7vmin;fill:none;stroke:#fff;stroke-width:2;stroke-linecap:round;stroke-linejoin:round}
</style>
<header><h1>LM Line</h1><p id="s">جارٍ الاتصال…</p></header>
<main><video id="them" autoplay playsinline class="off"></video><video id="me" autoplay playsinline muted class="off"></video><div id="face">LM</div></main>
<nav>
<button id="mic"><i><svg viewBox="0 0 24 24"><path d="M9 5a3 3 0 016 0v6a3 3 0 01-6 0zM5 11a7 7 0 0014 0M12 18v3M4 3l16 18"/></svg></i>كتم</button>
<button id="cam"><i><svg viewBox="0 0 24 24"><path d="M3 7h11v10H3zM14 10l7-3v10l-7-3"/></svg></i>فيديو</button>
<button id="flip"><i><svg viewBox="0 0 24 24"><path d="M4 9a8 8 0 0114-2l2 2M20 4v5h-5M20 15a8 8 0 01-14 2l-2-2M4 20v-5h5"/></svg></i>قلب</button>
<button id="end"><i><svg viewBox="0 0 24 24"><path d="M3 15c5-6 13-6 18 0l-3 3-3-2v-3c-2-.7-4-.7-6 0v3l-3 2z"/></svg></i><span id="endText">إنهاء</span></button>
</nav>
<script>
const $=i=>document.getElementById(i), wantVideo=new URLSearchParams(location.search).get('video')==='1';
const me=Math.random().toString(36).slice(2), base=location.pathname, remote=new MediaStream();
let pc, mic, cam, sender, timer, clock, seconds=0, facing='user', ended=false, muted=false, waiting=[];
const say=t=>$('s').textContent=t;
const send=m=>fetch(base+'/signal',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({from:me,msg:m})});
function preview(){const on=!!cam;$('me').srcObject=on?new MediaStream([cam]):null;$('me').classList.toggle('off',!on);$('cam').classList.toggle('on',on)}
async function openCamera(){const s=await navigator.mediaDevices.getUserMedia({video:{facingMode:facing}});return s.getVideoTracks()[0]}
async function setCamera(on){
  if(cam){cam.stop();cam=null}
  if(on){try{cam=await openCamera()}catch(e){say('اسمح باستخدام الكاميرا')}}
  if(sender)await sender.replaceTrack(cam||null);
  preview()
}
async function handle(m){
  if(m.join){
    pc.addTrack(mic,new MediaStream([mic]));
    sender=pc.addTransceiver('video',{direction:'sendrecv'}).sender;await sender.replaceTrack(cam||null);
    await pc.setLocalDescription(await pc.createOffer());await send({sdp:pc.localDescription})
  }else if(m.sdp){
    await pc.setRemoteDescription(m.sdp);
    if(m.sdp.type==='offer'){
      pc.addTrack(mic,new MediaStream([mic]));
      const t=pc.getTransceivers().find(x=>x.receiver.track.kind==='video');
      if(t){t.direction='sendrecv';sender=t.sender;await sender.replaceTrack(cam||null)}
      await pc.setLocalDescription(await pc.createAnswer());await send({sdp:pc.localDescription})
    }
    for(const c of waiting.splice(0))await pc.addIceCandidate(c)
  }else if(m.ice){pc.remoteDescription?await pc.addIceCandidate(m.ice):waiting.push(m.ice)}
  else if(m.bye)finish('أنهى الطرف الآخر المكالمة')
}
async function poll(){
  try{const r=await(await fetch(base+'/poll?from='+me)).json();for(const m of r.items){if(pc)await handle(m)}}catch(e){}
  if(pc)timer=setTimeout(poll,1000)
}
function showRemote(){const v=remote.getVideoTracks()[0], on=!!v&&!v.muted;$('them').classList.toggle('off',!on);$('face').classList.toggle('off',on)}
function finish(text){
  ended=true;clearTimeout(timer);clearInterval(clock);
  if(pc){pc.close();pc=null}
  if(mic)mic.stop();if(cam)cam.stop();cam=null;preview();
  $('them').srcObject=null;$('them').classList.add('off');$('face').classList.remove('off');
  say(text);$('endText').textContent='العودة'
}
async function start(){
  ended=false;seconds=0;$('endText').textContent='إنهاء';say('جارٍ الاتصال…');
  try{mic=(await navigator.mediaDevices.getUserMedia({audio:true})).getAudioTracks()[0]}catch(e){return finish('اسمح باستخدام الميكروفون ثم أعد فتح المكالمة')}
  mic.enabled=!muted;
  if(wantVideo)await setCamera(true);
  pc=new RTCPeerConnection({iceServers:[{urls:'stun:stun.l.google.com:19302'}]});
  pc.ontrack=e=>{remote.addTrack(e.track);$('them').srcObject=remote;e.track.onmute=e.track.onunmute=showRemote;showRemote();$('them').play().catch(()=>say('المس الشاشة لتشغيل الصوت'))};
  pc.onicecandidate=e=>e.candidate&&send({ice:e.candidate});
  pc.onconnectionstatechange=()=>{
    if(!pc)return;
    if(pc.connectionState==='connected'){clearInterval(clock);clock=setInterval(()=>{seconds++;say(Math.floor(seconds/60)+':'+String(seconds%60).padStart(2,'0'))},1000)}
    if(pc.connectionState==='failed')finish('تعذر الاتصال بين الشبكتين')
  };
  say('يرنّ… بانتظار الطرف الآخر');
  const r=await send({join:true});if(!r.ok)return finish('المكالمة منتهية أو ممتلئة');
  poll()
}
$('mic').onclick=()=>{muted=!muted;if(mic)mic.enabled=!muted;$('mic').classList.toggle('on',muted)};
$('cam').onclick=()=>{if(!ended)setCamera(!cam)};
$('flip').onclick=()=>{if(!ended&&cam){facing=facing==='user'?'environment':'user';setCamera(true)}else say('شغّل الفيديو أولاً')};
const back=()=>{location.href='intent://open#Intent;scheme=lmline;package=com.lmline.app;end'};
$('end').onclick=()=>{if(!ended){if(pc)send({bye:true});finish('انتهت المكالمة')}back()};
document.body.addEventListener('click',()=>{if($('them').srcObject)$('them').play().catch(()=>{})});
addEventListener('pagehide',()=>{if(pc)navigator.sendBeacon(base+'/signal',new Blob([JSON.stringify({from:me,msg:{bye:true}})],{type:'application/json'}))});
start();
</script></html>`;
