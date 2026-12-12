// Small review page for reports, served at /admin. Every action needs the admin key.
export const ADMIN_HTML = `<!DOCTYPE html>
<html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Yixin 后台</title>
<style>
body{font-family:system-ui,sans-serif;background:#15171c;color:#e8e8e8;margin:0;padding:16px;max-width:900px}
input,button{font-size:16px;padding:8px 12px;border-radius:8px;border:1px solid #444b5a;background:#22262e;color:#fff}
button{cursor:pointer;margin:2px}button.bad{border-color:#e07070}
.card{background:#1e222a;border-radius:12px;padding:12px 14px;margin:12px 0}
.r{font-size:14px;color:#b0b8c8;margin:4px 0}.tag{display:inline-block;padding:2px 8px;border-radius:6px;background:#2a2f3a;margin-right:6px}
h2{margin:6px 0}.muted{color:#888}
</style></head><body>
<h1>Yixin 撞球 · 检举复核</h1>
<p><input id="key" type="password" placeholder="管理员密码"> <button onclick="load()">载入</button></p>
<div class="card" id="bots"><h2>测试机器人 <span class="muted">（正式上架前删除）</span></h2><div class="muted">载入后显示。</div></div>
<div id="out" class="muted">输入密码后按载入。</div>
<script>
const R={name:"不当名字",cheat:"使用第三方程序",chat:"不当聊天内容"};
async function api(body){body.key=document.getElementById('key').value;
 const r=await fetch(location.origin+'/admin',{method:'POST',headers:{'content-type':'application/json'},body:JSON.stringify(body)});
 const j=await r.json(); if(j.error) throw new Error(j.error); return j;}
async function act(action,target,extra){try{await api(Object.assign({action,target},extra||{}));await load();}catch(e){alert(e.message)}}
function esc(s){return String(s==null?'':s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]))}
async function bots(){const el=document.getElementById('bots');
 try{const d=await api({action:'botsStatus'});
  let h='<h2>测试机器人 <span class="muted">（正式上架前删除）</span></h2>';
  h+='<p>状态：<b style="color:'+(d.enabled?'#6fe39b':'#e07070')+'">'+(d.enabled?'已开启':'已关闭')+'</b> · 等待 <input id="after" type="number" min="1" max="120" value="'+d.after+'" style="width:70px"> 秒没配到真人就配机器人 ';
  h+='<button onclick="botCfg('+(!d.enabled)+')">'+(d.enabled?'关闭':'开启')+'</button><button onclick="botCfg('+d.enabled+')">储存秒数</button></p>';
  h+='<p><button onclick="botAct(\\'botsCreate\\',{count:10})">新增 10 个机器人</button><button class="bad" onclick="if(confirm(\\'删除全部机器人帐号和它们的战绩？无法复原\\'))botAct(\\'botsDelete\\')">删除全部机器人</button></p>';
  if(!d.bots.length) h+='<div class="muted">目前没有机器人帐号。</div>';
  for(const b of d.bots) h+='<div class="r"><span class="tag">'+esc(b.name)+'</span>#'+esc(b.code)+' · 分数 '+b.r+' · '+b.games+' 场 '+b.wins+' 胜</div>';
  el.innerHTML=h;}catch(e){el.innerHTML='<h2>测试机器人</h2><div class="muted">错误：'+esc(e.message)+'</div>'}}
async function botCfg(on){try{await api({action:'botsConfig',enabled:on,after:Number(document.getElementById('after').value)||8});await bots();}catch(e){alert(e.message)}}
async function botAct(action,extra){try{await api(Object.assign({action},extra||{}));await bots();}catch(e){alert(e.message)}}
async function load(){bots();const out=document.getElementById('out');out.textContent='载入中…';
 try{const d=await api({action:'list'});let h='';
  const players=d.players.sort((a,b)=>Object.keys(b.reports).length-Object.keys(a.reports).length);
  if(!players.length) h+='<p class="muted">目前没有检举。</p>';
  for(const p of players){const rs=Object.values(p.reports);const m=p.mod||{};
   h+='<div class="card"><h2>'+esc(p.name)+' <span class="muted">#'+esc(p.code)+' · 分数 '+(p.r||0)+'</span></h2>';
   if(m.banned) h+='<span class="tag" style="background:#5a2a2a">已封禁</span>';
   if(m.mutedUntil>Date.now()) h+='<span class="tag">禁言到 '+new Date(m.mutedUntil).toLocaleString()+'</span>';
   for(const r of rs) h+='<div class="r"><span class="tag">'+R[r.reason]+'</span>'+new Date(r.t).toLocaleString()+(r.handled?' · 已自动处理':'')+(r.text?' · “'+esc(r.text)+'”':'')+(r.room?' · 对局 '+esc(r.room):'')+'</div>';
   h+='<div>'+(m.banned?'<button onclick="act(\\'unban\\',\\''+p.uid+'\\')">解封</button>':'<button class="bad" onclick="act(\\'ban\\',\\''+p.uid+'\\')">封号</button>')
     +'<button onclick="act(\\'resetName\\',\\''+p.uid+'\\')">重置名字</button><button onclick="act(\\'mute\\',\\''+p.uid+'\\')">禁言 24 小时</button>'
     +'<button onclick="act(\\'unmute\\',\\''+p.uid+'\\')">解除禁言</button><button onclick="act(\\'resetScore\\',\\''+p.uid+'\\')">分数归零</button>'
     +'<button onclick="act(\\'clearReports\\',\\''+p.uid+'\\')">清除检举</button></div></div>';}
  const flags=Object.entries(d.flags||{});
  if(flags.length){h+='<h1>可疑对局</h1>';for(const [room,f] of flags){h+='<div class="card"><div>对局 '+esc(room)+' · '+(f.note==='disputed'?'双方结果不一致':'物理结果对不上')+' · '+new Date(f.t).toLocaleString()+'</div><div class="r">'+esc(f.p0)+' vs '+esc(f.p1)+'</div><button class="bad" onclick="act(\\'ban\\',\\''+f.p0+'\\')">封 P1</button><button class="bad" onclick="act(\\'ban\\',\\''+f.p1+'\\')">封 P2</button><button onclick="act(\\'clearFlag\\',\\'\\',{room:\\''+room+'\\'})">忽略</button></div>';}}
  out.innerHTML=h;}catch(e){out.textContent='错误：'+e.message}}
</script></body></html>`;
