package com.madplus.lobby

/** The page people open to watch a live race. It only reads /v1/live/{code}; it has no secrets. */
object LiveViewPage {
    val HTML: String = """<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Mad+ Live race</title>
<style>
:root{--bg:#0e1016;--card:#161922;--line:#262a36;--text:#eef1f6;--mute:#8b93a7;--green:#00f477;--purple:#d96bff}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--text);font:14px/1.4 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
body.overlay{background:transparent}
header{display:flex;gap:12px;align-items:center;padding:14px 18px;border-bottom:1px solid var(--line)}
.logo{font-weight:900;font-size:20px;letter-spacing:-.5px}.logo b{color:var(--green)}
.title{flex:1;min-width:0}.title div:first-child{font-weight:700}.title div:last-child{color:var(--mute);font-size:12px}
.pill{padding:4px 10px;border-radius:999px;font-weight:800;font-size:12px;background:#3a2a2e;color:#ff7b7b}
.pill.live{background:#0e3a24;color:var(--green)}
#flag{display:none;margin:12px 18px 0;padding:12px;border-radius:12px;text-align:center;font-weight:900;letter-spacing:.5px}
main{display:flex;gap:14px;padding:14px 18px;align-items:flex-start;flex-wrap:wrap}
#mapbox{flex:2 1 520px;background:var(--card);border-radius:20px;overflow:hidden;position:relative;min-height:340px}
body.overlay #mapbox{background:transparent}
canvas{display:block;width:100%;height:68vh;min-height:340px}
#msg{position:absolute;inset:0;display:flex;align-items:center;justify-content:center;color:var(--mute);text-align:center;padding:24px}
#list{flex:1 1 260px;background:var(--card);border-radius:20px;padding:14px}
#list h3{margin:0 0 8px;font-size:11px;color:var(--mute);letter-spacing:1px}
.row{display:flex;align-items:center;gap:10px;padding:7px 0;border-top:1px solid var(--line)}
.row:first-of-type{border-top:0}
.pos{width:22px;color:var(--mute);font-weight:800}
.dot{width:10px;height:10px;border-radius:5px}
.nm{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;font-weight:600}
.sp{color:var(--mute);font-variant-numeric:tabular-nums}
.note{color:var(--mute);font-size:11px;margin-top:10px}
form{max-width:380px;margin:12vh auto;padding:24px;background:var(--card);border-radius:20px;text-align:center}
input{width:100%;padding:12px;border-radius:12px;border:1px solid var(--line);background:#0e1016;color:var(--text);font:700 20px monospace;text-align:center;text-transform:uppercase}
button{margin-top:12px;width:100%;padding:12px;border:0;border-radius:12px;background:var(--green);color:#04170c;font-weight:900;font-size:15px}
body.overlay header,body.overlay #list,body.overlay .note{display:none}
</style></head>
<body>
<div id="app"></div>
<script>
(function(){
var params=new URLSearchParams(location.search);
var parts=location.pathname.split('/').filter(Boolean);
var code=(parts[1]||params.get('code')||'').trim();
if(params.get('overlay')==='1')document.body.className='overlay';
var app=document.getElementById('app');
var COLORS=['#d96bff','#3e8be0','#ffe400','#ff8a1e','#2fb5b5','#e5a100','#ff6b9a','#8b5cf6'];
if(!code){
  app.innerHTML='<form id="f"><div class="logo">Mad<b>+</b></div><p style="color:#8b93a7">Enter the live race code</p><input id="c" maxlength="9" placeholder="XXXX-XXXX" autofocus><button>Watch</button></form>';
  document.getElementById('f').onsubmit=function(e){e.preventDefault();var v=document.getElementById('c').value.trim();if(v)location.href='/live/'+encodeURIComponent(v)};
  return;
}
app.innerHTML='<header><div class="logo">Mad<b>+</b></div><div class="title"><div id="t">Live race</div><div id="s">Connecting...</div></div><div class="pill" id="p">OFFLINE</div></header><div id="flag"></div><main><div id="mapbox"><canvas id="cv"></canvas><div id="msg">Waiting for the broadcaster...</div></div><div id="list"><h3>ON TRACK</h3><div id="rows"></div><div class="note">Order follows the position on the track. Laps are not counted yet.</div></div></main>';
var cv=document.getElementById('cv'),ctx=cv.getContext('2d');
var data=null,cars={},geo=null,order=[];
var FLAGS={GREEN:['GREEN FLAG - RACING','#14c864'],RED:['RED FLAG','#e5393a'],DEPLOYED:['SAFETY CAR DEPLOYED','#e5a100'],ENDING:['SAFETY CAR ENDING','#e5a100'],CONTROL:['RACE CONTROL','#3e8be0']};

function buildGeo(track){
  if(!track||!track.line||track.line.length<8){geo=null;return}
  var l=track.line,minX=1e9,maxX=-1e9,minZ=1e9,maxZ=-1e9,i;
  for(i=0;i<l.length;i++){minX=Math.min(minX,l[i][0]);maxX=Math.max(maxX,l[i][0]);minZ=Math.min(minZ,l[i][1]);maxZ=Math.max(maxZ,l[i][1])}
  geo={line:l,minX:minX,maxX:maxX,minZ:minZ,maxZ:maxZ,finish:track.finish||null,fi:0};
  if(geo.finish){geo.fi=nearest((geo.finish[0]+geo.finish[2])/2,(geo.finish[1]+geo.finish[3])/2)}
}
function nearest(x,z){
  var best=0,bd=1e18,l=geo.line;
  for(var i=0;i<l.length;i++){var dx=l[i][0]-x,dz=l[i][1]-z,d=dx*dx+dz*dz;if(d<bd){bd=d;best=i}}
  return best;
}
function progress(c){
  if(!geo)return 0;
  var n=geo.line.length;
  return(((nearest(c.tx,c.tz)-geo.fi)%n)+n)%n/n;
}
function apply(d){
  data=d;
  var ids={};
  for(var i=0;i<d.cars.length;i++){
    var c=d.cars[i];ids[c.id]=1;
    var o=cars[c.id];
    if(!o){o=cars[c.id]={x:c.x,z:c.z}}
    o.tx=c.x;o.tz=c.z;o.name=c.name||('Driver '+c.id);o.spd=c.spd;o.me=!!c.me;o.id=c.id;
  }
  for(var k in cars){if(!ids[k])delete cars[k]}
  if(d.track&&(!geo||geo.sig!==d.track.line.length+':'+d.track.line[0])){buildGeo(d.track);if(geo)geo.sig=d.track.line.length+':'+d.track.line[0]}
  var list=[];for(var id in cars){var cc=cars[id];cc.prog=progress(cc);list.push(cc)}
  list.sort(function(a,b){return b.prog-a.prog});order=list;
  document.getElementById('t').textContent=d.title||(d.trackId?d.trackId.replace(/-/g,' '):'Live race');
  document.getElementById('s').textContent=(d.lap?('Lap '+d.lap+' - '):'')+list.length+' cars';
  var p=document.getElementById('p');p.textContent=d.live?'LIVE':'OFFLINE';p.className='pill'+(d.live?' live':'');
  var f=document.getElementById('flag'),fl=FLAGS[d.flag];
  if(fl){f.style.display='block';f.style.background=fl[1];f.textContent=fl[0]}else f.style.display='none';
  var rows='';
  for(var i2=0;i2<list.length;i2++){var r=list[i2];
    rows+='<div class="row"><div class="pos">'+(i2+1)+'</div><div class="dot" style="background:'+(r.me?'#00f477':COLORS[r.id%COLORS.length])+'"></div><div class="nm">'+esc(r.name)+(r.me?' (host)':'')+'</div><div class="sp">'+r.spd+' km/h</div></div>';
  }
  document.getElementById('rows').innerHTML=rows||'<div class="sp">No cars yet</div>';
  var m=document.getElementById('msg');
  m.style.display=(geo&&list.length>=0&&d.live!==undefined&&geo)?'none':'flex';
  if(!geo)m.textContent=d.live?'The track appears as soon as the broadcaster\'s lap tracker recognises it.':'Waiting for the broadcaster...';
}
function esc(s){return String(s).replace(/[&<>"]/g,function(c){return{'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]})}

function poll(){
  fetch('/v1/live/'+encodeURIComponent(code),{cache:'no-store'}).then(function(r){
    if(r.status===404){document.getElementById('msg').style.display='flex';document.getElementById('msg').textContent='This live race was not found or has ended.';document.getElementById('p').className='pill';document.getElementById('p').textContent='ENDED';return null}
    return r.json();
  }).then(function(d){if(d)apply(d)}).catch(function(){}).then(function(){setTimeout(poll,400)});
}
function draw(){
  var dpr=window.devicePixelRatio||1,w=cv.clientWidth,h=cv.clientHeight;
  if(cv.width!==w*dpr||cv.height!==h*dpr){cv.width=w*dpr;cv.height=h*dpr}
  ctx.setTransform(dpr,0,0,dpr,0,0);ctx.clearRect(0,0,w,h);
  if(geo){
    var pad=30,rx=Math.max(geo.maxX-geo.minX,1),rz=Math.max(geo.maxZ-geo.minZ,1);
    var s=Math.min((w-2*pad)/rx,(h-2*pad)/rz),ox=(w-rx*s)/2,oy=(h-rz*s)/2;
    var X=function(x){return ox+(x-geo.minX)*s},Y=function(z){return oy+(geo.maxZ-z)*s};
    ctx.lineJoin='round';ctx.lineCap='round';
    ctx.beginPath();for(var i=0;i<geo.line.length;i++){var p=geo.line[i];if(i)ctx.lineTo(X(p[0]),Y(p[1]));else ctx.moveTo(X(p[0]),Y(p[1]))}
    ctx.closePath();ctx.strokeStyle='#2a2d38';ctx.lineWidth=16;ctx.stroke();
    ctx.strokeStyle='rgba(63,208,188,.55)';ctx.lineWidth=2;ctx.stroke();
    if(geo.finish){ctx.beginPath();ctx.moveTo(X(geo.finish[0]),Y(geo.finish[1]));ctx.lineTo(X(geo.finish[2]),Y(geo.finish[3]));ctx.strokeStyle='#fff';ctx.lineWidth=3;ctx.stroke()}
    var arr=[];for(var id in cars)arr.push(cars[id]);
    arr.sort(function(a,b){return(a.me?1:0)-(b.me?1:0)});
    ctx.font='bold 11px system-ui';ctx.textAlign='center';
    for(var j=0;j<arr.length;j++){var c=arr[j];
      c.x+=(c.tx-c.x)*.35;c.z+=(c.tz-c.z)*.35;
      var px=X(c.x),py=Y(c.z),r=c.me?8:6.5;
      ctx.beginPath();ctx.arc(px,py,r+3,0,7);ctx.fillStyle='rgba(0,0,0,.6)';ctx.fill();
      ctx.beginPath();ctx.arc(px,py,r,0,7);ctx.fillStyle=c.me?'#00f477':COLORS[c.id%COLORS.length];ctx.fill();
      ctx.fillStyle='#fff';ctx.fillText(c.name.slice(0,12),px,py-r-6);
    }
  }
  requestAnimationFrame(draw);
}
poll();draw();
})();
</script></body></html>"""
}
