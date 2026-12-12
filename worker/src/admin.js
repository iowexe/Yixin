// Admin page served at /admin. The page's script lives in admin-client.js and the replay physics
// in replay.js; both are real JavaScript files served as text, so nothing here needs escaping.
export const ADMIN_HTML = String.raw`<!DOCTYPE html>
<html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Yixin 后台</title>
<style>
body{font-family:system-ui,sans-serif;background:#15171c;color:#e8e8e8;margin:0;padding:16px;max-width:980px}
input,button,textarea,select{font-size:16px;padding:8px 12px;border-radius:8px;border:1px solid #444b5a;background:#22262e;color:#fff;font-family:inherit}
button{cursor:pointer;margin:2px}button.bad{border-color:#e07070}button.ok{border-color:#6fe39b}
.card{background:#1e222a;border-radius:12px;padding:12px 14px;margin:12px 0}
.r{font-size:14px;color:#b0b8c8;margin:6px 0}.tag{display:inline-block;padding:2px 8px;border-radius:6px;background:#2a2f3a;margin-right:6px}
.rep{font-size:13px;color:#9aa3b5;margin:2px 0 8px 12px;border-left:3px solid #2a2f3a;padding-left:8px}
.warn{color:#ffb74d}h2{margin:6px 0}.muted{color:#888}
#modal{display:none;position:fixed;inset:0;background:rgba(0,0,0,.8);z-index:9;overflow:auto}
#modal .box{background:#1e222a;max-width:1000px;margin:20px auto;border-radius:12px;padding:14px}
#cv{width:100%;background:#000;border-radius:8px}
#chatlog{max-height:160px;overflow:auto;font-size:14px}
.row{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
</style></head><body>
<h1>Yixin 撞球 · 后台</h1>
<p><input id="key" type="password" placeholder="管理员密码"> <button data-act="load">载入</button></p>
<div class="card" id="players"><h2>玩家物品</h2>
 <div class="row"><input id="pcode" placeholder="玩家好友码（6 位）" style="width:220px"> <button data-act="pWallet">查看</button>
 <input id="pcoins" type="number" value="10000" style="width:120px"> <button data-act="pGiveAll" class="ok">给予全部球杆 + 这些金币</button>
 <button data-act="pAddCoins">只加金币</button></div>
 <div id="pout" class="r"></div></div>
<div class="card" id="mail"><h2>邮件</h2><div class="muted">载入后显示。</div></div>
<div class="card" id="bots"><h2>测试机器人 <span class="muted">（正式上架前删除）</span></h2><div class="muted">载入后显示。</div></div>
<h1>检举</h1>
<div id="out" class="muted">输入密码后按载入。</div>
<div id="modal"><div class="box">
 <div class="row"><h2 id="rtitle" style="flex:1">对局回放</h2><button data-act="rclose">关闭</button></div>
 <canvas id="cv" width="1400" height="760"></canvas>
 <div class="row" style="margin-top:8px">
  <button data-act="rprev">◀ 上一杆</button><button data-act="rplay">▶ 播放这一杆</button><button data-act="rnext">下一杆 ▶</button>
  <button data-act="rall">连续播放全部</button>
  <select id="rspeed"><option value="0.5">0.5 倍速</option><option value="1" selected>1 倍速</option><option value="2">2 倍速</option><option value="4">4 倍速</option></select>
 </div>
 <div id="rinfo" class="r"></div>
 <div id="chatlog" class="r"></div>
</div></div>
<script src="/admin/replay.js"></script>
<script src="/admin/app.js"></script>
</body></html>`;
